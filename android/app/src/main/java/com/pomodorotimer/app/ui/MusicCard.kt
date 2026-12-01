package com.pomodorotimer.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pomodorotimer.app.BuildConfig
import com.pomodorotimer.app.data.MusicDownloads
import com.pomodorotimer.app.data.MusicClient
import com.pomodorotimer.app.data.MusicLibraryCache
import com.pomodorotimer.app.data.MusicRepository
import com.pomodorotimer.app.data.MusicTrack
import com.pomodorotimer.app.domain.Language
import com.pomodorotimer.app.domain.MusicMode
import com.pomodorotimer.app.service.MusicPlayback
import com.pomodorotimer.app.service.MusicService
import com.pomodorotimer.app.ui.i18n.LocalUiText
import com.pomodorotimer.app.ui.theme.Dimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Clear
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

/** Show cached tracks immediately and refresh the current account’s catalogue in the background. */
@Composable
fun MusicCard(controller: WorkspaceController) {
    val text = LocalUiText.current
    val context = LocalContext.current.applicationContext
    val settings = controller.state.settings
    val english = settings.language == Language.EN
    val account = controller.account
    val client = remember { MusicClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY) }
    var tracks by remember(account) {
        val cached = account?.let { MusicLibraryCache.load(context, it) }
        val queue = MusicRepository.loadQueue(context)
        val legacy = queue?.trackIds?.mapIndexedNotNull { index, id ->
            queue.titles.getOrNull(index)?.let { MusicTrack(id, it, "", 0) }
        }.orEmpty()
        mutableStateOf(cached ?: legacy)
    }
    val queueRevision = MusicDownloads.queueRevision
    val queue = remember(account, queueRevision) { MusicRepository.loadQueue(context) }
    var loading by remember(account) { mutableStateOf(account != null && tracks.isEmpty()) }
    var loadFailed by remember(account) { mutableStateOf(false) }

    suspend fun refreshCatalogue(owner: String): List<MusicTrack> {
        val remote = controller.withCloudSession(owner, client::tracks)
        if (controller.account == owner) {
            MusicLibraryCache.save(context, owner, remote)
            MusicDownloads.catalogueChanged(context, remote)
            tracks = remote
        }
        return remote
    }

    LaunchedEffect(account) {
        if (account == null || !MusicLibraryCache.needsRefresh(context, account)) {
            loading = false
            return@LaunchedEffect
        }
        for (attempt in 0..1) {
            try {
                refreshCatalogue(account)
                loading = false
                return@LaunchedEffect
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (attempt == 0 && tracks.isEmpty()) delay(1_500)
                else break
            }
        }
        loadFailed = true
        loading = false
    }

    fun localPath(track: MusicTrack): String? {
        val old = queue?.trackIds?.indexOf(track.id) ?: -1
        val path = if (old >= 0) queue?.paths?.getOrNull(old) else null
        val matching = path != null && (track.revision == 0 || path.endsWith("-${track.revision}.mp3"))
        return path?.takeIf { matching && java.io.File(it).isFile && java.io.File(it).length() > 0 }
    }

    fun playTrack(track: MusicTrack) {
        if (MusicDownloads.statuses[track.id]?.active == true) return
        if (localPath(track) != null && queue != null) {
            controller.updateSettings { it.copy(musicTrackId = track.id) }
            val index = queue.trackIds.indexOf(track.id)
            if (index >= 0 && index < queue.paths.size) {
                if (MusicPlayback.path == queue.paths[index] && !MusicPlayback.playing) MusicService.resume(context)
                else MusicService.play(context, queue.paths, queue.titles, index)
            }
        } else if (account != null) {
            MusicDownloads.start(context, track, account, tracks) { progress ->
                try {
                    controller.withCloudSession(account) { session ->
                        client.download(context, session, track, progress)
                    }
                } catch (unavailable: MusicClient.TrackUnavailableException) {
                    refreshCatalogue(account)
                    // Let the next tap use the newly displayed revision or remove the retired song.
                    throw unavailable
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        SwitchPreference(
            title = text.musicEnabled,
            checked = settings.musicEnabled,
            onCheckedChange = { value -> controller.updateSettings { it.copy(musicEnabled = value) } },
        )
        SwitchPreference(
            title = text.musicDuringBreak,
            checked = settings.musicDuringBreak,
            onCheckedChange = { value -> controller.updateSettings { it.copy(musicDuringBreak = value) } },
        )
        Spacer(Modifier.height(8.dp))
        TabRowWithContour(
            listOf(text.modeSingle, text.modeSequence, text.modeShuffle),
            settings.musicMode.ordinal,
            { index -> controller.updateSettings { it.copy(musicMode = MusicMode.entries[index]) } },
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = Dimens.SelectorRadius,
            indication = null,
        )
        Spacer(Modifier.height(8.dp))
        tracks.forEach { track ->
            val downloaded = localPath(track) != null
            val download = MusicDownloads.statuses[track.id]
            val isPlayingTrack = MusicPlayback.playing && localPath(track) == MusicPlayback.path
            val detail = when {
                download?.active == true && download.progress != null -> "${(download.progress * 100).toInt()}%"
                download?.active == true -> text.loading
                download?.failed == true -> text.downloadFailed
                else -> track.artist
            }
            BasicComponent(
                title = track.title,
                summary = detail.takeIf { it.isNotBlank() },
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)),
                enabled = download?.active != true,
                endActions = {
                    if (download?.active == true) {
                        IconButton(onClick = { MusicDownloads.cancel(track.id) }, modifier = Modifier.size(48.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(progress = download.progress, size = 30.dp, modifier = Modifier.size(30.dp))
                                Icon(imageVector = MiuixIcons.Clear, contentDescription = (if (english) "Cancel download" else "取消下载") + " " + track.title, modifier = Modifier.size(15.dp))
                            }
                        }
                    } else {
                        IconButton(onClick = { if (isPlayingTrack) MusicService.pause(context) else playTrack(track) }, modifier = Modifier.size(48.dp)) {
                            Icon(if (isPlayingTrack) OutlineIcons.Pause else if (downloaded) OutlineIcons.Play else OutlineIcons.Download, contentDescription = (if (isPlayingTrack) text.pause else if (downloaded) text.play else text.download) + " " + track.title, tint = colorScheme.primary, modifier = Modifier.size(22.dp))
                        }
                    }
                },
            )
        }
        if (tracks.isEmpty()) {
            if (loading) {
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(progress = null, size = 24.dp)
                }
            } else {
                val status = when {
                    account == null -> if (english) "Sign in to load your music" else "登录后加载音乐"
                    loadFailed -> if (english) "Couldn't load music" else "音乐加载失败"
                    else -> if (english) "No music available" else "暂无音乐"
                }
                Text(status, color = colorScheme.onSurfaceVariantSummary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        }
    }
}
