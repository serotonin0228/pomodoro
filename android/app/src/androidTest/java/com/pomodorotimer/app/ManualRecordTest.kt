package com.pomodorotimer.app

import com.pomodorotimer.app.data.StateCodec
import com.pomodorotimer.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class ManualRecordTest {
    @Test fun fractionalPauseSurvivesSyncAndOlderSnapshotsDefaultToZero() {
        val state = initialState("phone", 1000)
        val running = state.copy(timer = state.timer.copy(startedAt = 1000, status = TimerStatus.RUNNING))
        val paused = pauseState(running, 2999)
        assertEquals(paused.timer, StateCodec.decode(StateCodec.encode(paused))?.timer)
        assertEquals(0L, StateCodec.decode(StateCodec.encode(state))?.timer?.elapsedRemainderMs)
    }

    @Test fun manualRecordSurvivesWorkspaceRoundTrip() {
        val state = initialState("phone", 200_000).logFocus(Segment(100_000, 200_000), "阅读", 200_000)
        val decoded = requireNotNull(StateCodec.decode(StateCodec.encode(state)))
        assertEquals(state.records, decoded.records)
        assertTrue(decoded.records.single().isManual)
    }
}
