package com.pomodorotimer.app.data

import com.pomodorotimer.app.domain.AppState
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.util.UUID
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/** Minimal Supabase client: password auth, one workspace document, optimistic concurrency. */
class CloudClient(
    private val baseUrl: String,
    private val anonKey: String,
) {

    data class Session(val userId: String, val accessToken: String, val refreshToken: String)
    data class CloudRow(val revision: Long, val state: AppState, val writer: String)
    class ConflictException : Exception("SYNC_CONFLICT")
    private class MissingChunkTransport : Exception()
    class InvalidCredentialsException : Exception("INVALID_CREDENTIALS")
    class AuthExpiredException : Exception("AUTH_EXPIRED")

    val configured: Boolean get() = baseUrl.isNotBlank() && anonKey.isNotBlank()

    suspend fun signIn(email: String, password: String): Session = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val json = JSONObject(request("POST", "/auth/v1/token?grant_type=password", body, token = null))
        sessionFrom(json)
    }

    suspend fun signUp(email: String, password: String): Session? = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password).toString()
        val json = JSONObject(request("POST", "/auth/v1/signup", body, token = null))
        if (json.has("access_token")) sessionFrom(json) else null
    }

    /** Fetch the current account identity when older stored sessions lack an email claim. */
    suspend fun accountEmail(session: Session): String? = withContext(Dispatchers.IO) {
        val user = JSONObject(request("GET", "/auth/v1/user", null, session.accessToken))
        if (user.optString("id") != session.userId) return@withContext null
        user.optString("email").takeIf { it.isNotBlank() }
    }

    suspend fun refresh(session: Session): Session = withContext(Dispatchers.IO) {
        val body = JSONObject().put("refresh_token", session.refreshToken).toString()
        val json = JSONObject(request("POST", "/auth/v1/token?grant_type=refresh_token", body, token = null))
        sessionFrom(json)
    }

    suspend fun fetch(session: Session, afterRevision: Long? = null): CloudRow? = withContext(Dispatchers.IO) {
        val info = try {
            val filter = afterRevision?.let { "?after_revision=$it" }.orEmpty()
            val raw = request("GET", "/rest/v1/rpc/workspace_info$filter", null, session.accessToken)
            if (raw.trim() == "null") return@withContext null
            JSONObject(raw)
        } catch (_: MissingChunkTransport) {
            return@withContext fetchWorkspaceRow(session, afterRevision)
        }
        val revision = info.getLong("revision")
        val length = info.getInt("length")
        if (length <= SMALL_WORKSPACE_CHARS) {
            val decoded = fetchWorkspaceRow(session, afterRevision)
            if (decoded == null || decoded.revision != revision) throw ConflictException()
            return@withContext decoded
        }
        val payload = StringBuilder()
        var position = 0
        while (position < length) {
            ensureActive()
            val raw = request(
                "GET", "/rest/v1/rpc/workspace_read_chunk?expected_revision=$revision&start_at=$position",
                null, session.accessToken,
            )
            val part = JSONTokener(raw).nextValue() as? String ?: throw ConflictException()
            if (part.isEmpty()) throw ConflictException()
            payload.append(part)
            position += part.codePointCount(0, part.length)
        }
        check(position == length) { "Incomplete workspace" }
        val state = StateCodec.decode(payload.toString()) ?: error("Invalid cloud workspace")
        CloudRow(revision, state, info.getString("writer"))
    }

    private fun fetchWorkspaceRow(session: Session, afterRevision: Long?): CloudRow? {
        val filter = afterRevision?.let { "&revision=gt.$it" }.orEmpty()
        val raw = request(
            "GET",
            "/rest/v1/workspaces?select=revision,payload,writer&user_id=eq.${session.userId}$filter",
            null,
            session.accessToken,
        )
        val array = org.json.JSONArray(raw)
        if (array.length() == 0) return null
        val row = array.getJSONObject(0)
        val state = StateCodec.decode(row.getJSONObject("payload").toString())
            ?: throw IllegalStateException("Invalid cloud workspace")
        return CloudRow(row.optLong("revision", 1L), state, row.optString("writer"))
    }

    suspend fun save(session: Session, state: AppState, revision: Long, device: String): CloudRow =
        withContext(Dispatchers.IO) {
            val payload = StateCodec.encode(state)
            val bytes = payload.toByteArray(Charsets.UTF_8)
            val revisionArgs = JSONObject().put("expected_revision", revision).put("device_id", device)
            val result = if (bytes.size > SMALL_WORKSPACE_CHARS) try {
                val upload = UUID.randomUUID().toString()
                val chunks = Base64.encodeToString(bytes, Base64.NO_WRAP).chunked(180_000)
                chunks.forEachIndexed { index, chunk ->
                    ensureActive()
                    val body = JSONObject().put("upload", upload).put("part_index", index).put("chunk", chunk)
                    request("POST", "/rest/v1/rpc/workspace_put_chunk", body.toString(), session.accessToken)
                }
                ensureActive()
                val body = revisionArgs.put("upload", upload).put("chunk_count", chunks.size)
                JSONObject(workspaceWrite("workspace_save_chunks", body, session))
            } catch (_: MissingChunkTransport) {
                JSONObject(workspaceWrite("save_workspace", JSONObject().put("expected_revision", revision).put("device_id", device).put("new_payload", JSONObject(payload)), session))
            } else {
                JSONObject(workspaceWrite("save_workspace", revisionArgs.put("new_payload", JSONObject(payload)), session))
            }
            CloudRow(
                revision = result.optLong("revision", revision + 1),
                state = result.optJSONObject("payload")?.let { StateCodec.decode(it.toString()) } ?: state,
                writer = result.optString("writer"),
            )
        }

    private fun workspaceWrite(path: String, body: JSONObject, session: Session): String =
        try {
            request("POST", "/rest/v1/rpc/$path", body.toString(), session.accessToken)
        } catch (error: IllegalStateException) {
            if (error.message?.contains("SYNC_CONFLICT") == true) throw ConflictException()
            throw error
        }

    /** Server-corrected clock, used to align records made on different devices. */
    suspend fun serverTime(session: Session): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val raw = request("POST", "/rest/v1/rpc/server_time", "{}", session.accessToken)
            raw.trim().toDoubleOrNull()?.toLong()
        }.getOrNull()
    }

    private fun sessionFrom(json: JSONObject): Session {
        val user = json.optJSONObject("user")
        val userId = user?.optString("id").orEmpty()
        val access = json.optString("access_token")
        if (userId.isEmpty() || access.isEmpty()) throw IllegalStateException("登录失败")
        return Session(userId, access, json.optString("refresh_token"))
    }

    private fun request(method: String, path: String, body: String?, token: String?): String {
        val connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("apikey", anonKey)
            setRequestProperty("Content-Type", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) doOutput = true
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.let {
                BufferedReader(InputStreamReader(it)).use { reader -> reader.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                if (code == 401 && token != null) throw AuthExpiredException()
                if (code == 404 && path.startsWith("/rest/v1/rpc/workspace_")) throw MissingChunkTransport()
                val error = runCatching { JSONObject(text) }.getOrNull()
                if (path.endsWith("grant_type=password") && error?.optString("error_code") == "invalid_credentials") {
                    throw InvalidCredentialsException()
                }
                val message = error?.optString("message").orEmpty()
                throw IllegalStateException(if (message.isNotBlank()) message else "HTTP $code")
            }
            return text
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val SMALL_WORKSPACE_CHARS = 240_000
        /** Reads the deployment settings baked into the build; empty means cloud is off. */
        fun fromBuildConfig(url: String, key: String): CloudClient = CloudClient(url, key)
    }
}
