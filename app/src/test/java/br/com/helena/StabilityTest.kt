package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilityTest {
    private fun record(status: WorkStatus, updated: Long) =
        WorkRecord("lab:x", "Laboratório", WorkKind.COMPUTE, status, "Casos verificados", updated = updated)

    @Test
    fun runningWithoutProgressIsFlaggedAfterFourMinutes() {
        val now = 10 * 60_000L
        assertNull(stalledNotice(record(WorkStatus.RUNNING, now - 90_000), now))
        val notice = stalledNotice(record(WorkStatus.RUNNING, now - 5 * 60_000), now)
        assertNotNull(notice)
        assertTrue(notice!!.startsWith("Sem progresso há 5 min"))
        assertNull(stalledNotice(record(WorkStatus.PAUSED, 0), now))
    }

    @Test
    fun wakeLockRenewsOnlyWhileWorkRuns() {
        assertTrue(WakeRenewMs < WakeLockMs)
        assertTrue(wakeShouldRenew(1))
        assertFalse(wakeShouldRenew(0))
        assertEquals(60 * 60 * 1000L, WakeLockMs)
    }
}
