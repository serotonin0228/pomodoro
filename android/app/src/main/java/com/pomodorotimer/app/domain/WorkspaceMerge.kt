package com.pomodorotimer.app.domain

/** Preserve both histories; keep the most recently changed timer/settings as a consistent unit. */
fun mergeWorkspace(local: AppState, remote: AppState, allowPristine: Boolean = true): AppState {
    val pristine = allowPristine && local.records.isEmpty() && local.settings == Settings.Default &&
        local.timer.status == TimerStatus.IDLE && local.timer.mode == Mode.COUNTDOWN && local.round == 0 &&
        local.segments.isEmpty() && local.focusTags.isEmpty() && local.modeDrafts.isEmpty()
    val base = if (pristine || remote.updatedAt > local.updatedAt) remote else local
    return base.copy(records = mergeRecords(local.records, remote.records), focusTags = mergeFocusTags(local, remote), modeDrafts = mergeModeDrafts(local, remote))
}

/** Local edits made since the last acknowledged revision win, while both histories survive. */
fun mergePendingWorkspace(local: AppState, remote: AppState): AppState =
    local.copy(records = mergeRecords(local.records, remote.records), focusTags = mergeFocusTags(local, remote), modeDrafts = mergeModeDrafts(local, remote))

private fun mergeFocusTags(local: AppState, remote: AppState): List<String> =
    (local.focusTags + remote.focusTags).distinct().sorted()

private fun mergeModeDrafts(local: AppState, remote: AppState): Map<Mode, ModeDraft> =
    Mode.entries.mapNotNull { mode ->
        val a = local.modeDrafts[mode]
        val b = remote.modeDrafts[mode]
        val latest = if (a != null && (b == null || a.updatedAt >= b.updatedAt)) a else b
        latest?.let { mode to it }
    }.toMap()

/** Retain changes to independent fields, preferring the pending local value on a conflict. */
fun mergeSettings(base: Settings, local: Settings, remote: Settings): Settings {
    fun <T> choose(previous: T, pending: T, incoming: T): T = if (previous == pending) incoming else pending
    return Settings(
        focusMinutes = choose(base.focusMinutes, local.focusMinutes, remote.focusMinutes),
        breakMinutes = choose(base.breakMinutes, local.breakMinutes, remote.breakMinutes),
        longBreakMinutes = choose(base.longBreakMinutes, local.longBreakMinutes, remote.longBreakMinutes),
        rounds = choose(base.rounds, local.rounds, remote.rounds),
        dailyGoal = choose(base.dailyGoal, local.dailyGoal, remote.dailyGoal),
        goalType = choose(base.goalType, local.goalType, remote.goalType),
        dailySessions = choose(base.dailySessions, local.dailySessions, remote.dailySessions),
        weeklyMinutes = choose(base.weeklyMinutes, local.weeklyMinutes, remote.weeklyMinutes),
        streakMinutes = choose(base.streakMinutes, local.streakMinutes, remote.streakMinutes),
        theme = choose(base.theme, local.theme, remote.theme),
        notifications = choose(base.notifications, local.notifications, remote.notifications),
        autoBreak = choose(base.autoBreak, local.autoBreak, remote.autoBreak),
        autoFocus = choose(base.autoFocus, local.autoFocus, remote.autoFocus),
        sound = choose(base.sound, local.sound, remote.sound),
        musicDuringBreak = choose(base.musicDuringBreak, local.musicDuringBreak, remote.musicDuringBreak),
        musicEnabled = choose(base.musicEnabled, local.musicEnabled, remote.musicEnabled),
        musicTrack = choose(base.musicTrack, local.musicTrack, remote.musicTrack),
        musicTrackId = choose(base.musicTrackId, local.musicTrackId, remote.musicTrackId),
        musicMode = choose(base.musicMode, local.musicMode, remote.musicMode),
        language = choose(base.language, local.language, remote.language),
    )
}

/** An active session belongs to exactly one device. Older sessions without an owner stay usable. */
fun isForeignActive(timer: TimerSession, device: String): Boolean =
    (timer.status == TimerStatus.RUNNING || timer.status == TimerStatus.PAUSED) &&
        timer.device.isNotBlank() && timer.device != device

/** Adopt the authoritative timer while retaining independently created history and local settings. */
fun mergeRemoteTimer(local: AppState, remote: AppState, keepLocalSettings: Boolean): AppState {
    val remoteTimer = remote.timer
    val remoteStillActive = remoteTimer.status == TimerStatus.RUNNING || remoteTimer.status == TimerStatus.PAUSED
    // A former owner may finish offline before learning that this session was claimed.
    val localRecords = if (remoteStillActive && remote.records.none { it.id == remoteTimer.id }) {
        local.records.filterNot { it.id == remoteTimer.id }
    } else local.records
    return remote.copy(
        records = mergeRecords(localRecords, remote.records),
        focusTags = mergeFocusTags(local, remote),
        modeDrafts = mergeModeDrafts(local, remote),
        settings = if (keepLocalSettings) local.settings else remote.settings,
        updatedAt = if (keepLocalSettings) maxOf(local.updatedAt, remote.updatedAt) else remote.updatedAt,
    )
}

fun claimTimer(state: AppState, device: String, now: Long): AppState =
    state.copy(timer = state.timer.copy(device = device), updatedAt = maxOf(now, state.updatedAt + 1))

/** Move a locally started segment to a corrected clock without changing its elapsed time. */
fun rebaseRunningTimer(state: AppState, timerId: String?, oldOffset: Long, newOffset: Long): AppState {
    val timer = state.timer
    val start = timer.startedAt
    if (timer.id != timerId || timer.status != TimerStatus.RUNNING || start == null || oldOffset == newOffset) return state
    val delta = newOffset - oldOffset
    return state.copy(
        timer = timer.copy(startedAt = start + delta, createdAt = if (timer.createdAt == start) timer.createdAt + delta else timer.createdAt),
        updatedAt = state.updatedAt + delta,
    )
}
