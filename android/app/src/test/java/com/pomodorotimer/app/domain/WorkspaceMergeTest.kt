package com.pomodorotimer.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkspaceMergeTest {
    @Test fun pristineDeviceAdoptsCloudTimerAndSettings() {
        val local = initialState("local", now = 2000)
        val remote = initialState("remote", now = 1000).copy(settings = Settings.Default.copy(focusMinutes = 45))
        val merged = mergeWorkspace(local, remote)
        assertEquals(remote.settings, merged.settings)
        assertEquals(remote.timer, merged.timer)
    }

    @Test fun mergesHistoryAndKeepsNewerLocalTimer() {
        val oldRecord = FocusRecord("remote", Mode.COUNTDOWN, 1000, 2000, 1, listOf(Segment(1000, 2000)))
        val localRecord = FocusRecord("local", Mode.STOPWATCH, 3000, 4000, 1, listOf(Segment(3000, 4000)))
        val local = initialState("local", 8000).copy(records = listOf(localRecord), settings = Settings.Default.copy(focusMinutes = 30))
        val remote = initialState("remote", 5000).copy(records = listOf(oldRecord))
        val merged = mergeWorkspace(local, remote)
        assertEquals(setOf("local", "remote"), merged.records.map { it.id }.toSet())
        assertEquals(local.timer, merged.timer)
        assertEquals(local.settings, merged.settings)
    }
    @Test fun takeoverPreservesRunningTimeAndSession() {
        val original = initialState("a", 1000).let { it.copy(timer = it.timer.copy(status = TimerStatus.RUNNING, startedAt = 1000, elapsed = 30)) }
        val claimed = claimTimer(original, "b", 5000)
        assertEquals("b", claimed.timer.device)
        assertEquals(original.timer.copy(device = "b"), claimed.timer)
        assertEquals(original.segments, claimed.segments)
        assertEquals(true, isForeignActive(claimed.timer, "a"))
        assertEquals(false, isForeignActive(claimed.timer, "b"))
    }

    @Test fun remoteTimerPreservesLocalRecordsAndSettings() {
        val record = FocusRecord("local", Mode.STOPWATCH, 3000, 4000, 1, listOf(Segment(3000, 4000)))
        val local = initialState("a", 8000).copy(records = listOf(record), settings = Settings.Default.copy(focusMinutes = 30))
        val remote = initialState("b", 5000).let { it.copy(timer = it.timer.copy(status = TimerStatus.RUNNING, startedAt = 5000)) }
        val result = mergeRemoteTimer(local, remote, true)
        assertEquals(remote.timer, result.timer)
        assertEquals(local.settings, result.settings)
        assertEquals(listOf(record), result.records)
    }
    @Test fun delayedSyncAndTakeoverUseOriginalStartTime() {
        for (mode in Mode.entries) {
            val original = initialState("a", 100_000).let {
                it.copy(timer = it.timer.copy(mode = mode, status = TimerStatus.RUNNING, startedAt = 100_000))
            }
            // The update arrives eight seconds later; the receiver catches up immediately.
            val received = mergeRemoteTimer(initialState("b", 108_000), original, false)
            assertEquals(8L, elapsed(received.timer, 108_000))
            val claimed = claimTimer(received, "b", 113_000)
            assertEquals(elapsed(original.timer, 113_000), elapsed(claimed.timer, 113_000))
            assertEquals(displaySeconds(original.timer, 113_000), displaySeconds(claimed.timer, 113_000))
        }
    }

    @Test fun correctingClockAfterStartPreservesElapsedAndAlignsOtherDevice() {
        val original = initialState("a", 100_000).let {
            it.copy(timer = it.timer.copy(status = TimerStatus.RUNNING, startedAt = 100_000, createdAt = 100_000))
        }
        // Device A's clock was five seconds fast at the instant the timer was started.
        val corrected = rebaseRunningTimer(original, original.timer.id, 0, -5_000)
        assertEquals(elapsed(original.timer, 113_000), elapsed(corrected.timer, 108_000))
        assertEquals(95_000L, corrected.timer.startedAt)
        assertEquals(corrected, rebaseRunningTimer(corrected, "another-session", -5_000, 0))
    }
    @Test fun pendingLocalEndIsNotOverwrittenByPristineHeuristic() {
        val local = initialState("local", 10000)
        val oldRemote = initialState("local", 1000).let { it.copy(timer = it.timer.copy(status = TimerStatus.RUNNING, startedAt = 1000)) }
        assertEquals(local.timer, mergeWorkspace(local, oldRemote, allowPristine = false).timer)
    }
    @Test fun pendingLocalChangesSurviveACloudSnapshotWithLaterTimestamp() {
        val local = initialState("local", 1000).copy(settings = Settings.Default.copy(focusMinutes = 30))
        val oldCloud = initialState("local", 5000)
        assertEquals(local.settings, mergePendingWorkspace(local, oldCloud).settings)
        assertEquals(local.timer, mergePendingWorkspace(local, oldCloud).timer)
    }
    @Test fun staleCompletionDoesNotCreateHistoryWhileNewOwnerIsRunning() {
        val local = initialState("first", 1_000)
        val running = local.copy(timer = local.timer.copy(status = TimerStatus.RUNNING, startedAt = 1_000))
        val claimed = claimTimer(running, "second", 45_000)
        val staleCompletion = finishState(running, 61_000, completed = false)

        val merged = mergeRemoteTimer(staleCompletion, claimed, false)

        assertEquals(claimed.timer, merged.timer)
        assertEquals(emptyList<FocusRecord>(), merged.records)
    }

    @Test fun separateSettingsChangesSurviveTheMerge() {
        val base = Settings.Default
        val merged = mergeSettings(base, base.copy(focusMinutes = 45), base.copy(theme = ThemeMode.DARK))
        org.junit.Assert.assertEquals(45, merged.focusMinutes)
        org.junit.Assert.assertEquals(ThemeMode.DARK, merged.theme)
    }

    @Test fun clearingADraftRemainsAuthoritativeAfterSync() {
        val old = initialState("old", now = 1)
        val saved = ModeDraft(old.timer.copy(status = TimerStatus.PAUSED), emptyList(), 10)
        val cleared = ModeDraft(null, emptyList(), 12)
        val local = old.copy(modeDrafts = mapOf(Mode.COUNTDOWN to cleared))
        val remote = old.copy(modeDrafts = mapOf(Mode.COUNTDOWN to saved))
        org.junit.Assert.assertEquals(cleared, mergeWorkspace(local, remote).modeDrafts[Mode.COUNTDOWN])
    }
}
