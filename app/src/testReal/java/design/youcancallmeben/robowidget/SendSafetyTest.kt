package design.youcancallmeben.robowidget

import androidx.work.ExistingWorkPolicy
import design.youcancallmeben.robowidget.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class SendSafetyTest {
    private class Markers : AttemptMarkers {
        val ids = mutableSetOf<String>()
        override suspend fun has(workId: String) = workId in ids
        override suspend fun put(workId: String) { ids.add(workId) }
    }

    @Test fun writesAttemptMarkerBeforeSend() = runTest {
        val markers = Markers()
        val planner = SendPlanner(markers, { true }, { 100L })
        assertEquals(Outcome.Accepted, planner.run("job", 100L) {
            assertTrue("Marker must already be durable at send entry", markers.has("job"))
            Outcome.Accepted
        })
    }

    @Test fun interruptedWorkNeverSendsTwice() = runTest {
        val markers = Markers()
        val firstProcess = SendPlanner(markers, { true }, { 100L })
        var calls = 0
        firstProcess.run("job", 100L) { calls++; Outcome.Accepted }
        val freshProcess = SendPlanner(markers, { true }, { 105L })
        assertEquals(Outcome.Unconfirmed, freshProcess.run("job", 100L) { calls++; Outcome.Accepted })
        assertEquals(1, calls)
    }

    @Test fun staleTapSendsNothing() = runTest {
        val markers = Markers()
        val planner = SendPlanner(markers, { true }, { 20_001L })
        assertEquals(Outcome.Refused("Too late, tap again"), planner.run("job", 0L) {
            fail("Stale tap entered send")
            Outcome.Accepted
        })
        assertFalse(markers.has("job"))
    }

    @Test fun offlineTapSendsNothing() = runTest {
        val markers = Markers()
        val planner = SendPlanner(markers, { false }, { 100L })
        assertEquals(Outcome.Refused("No internet"), planner.run("job", 100L) {
            fail("Offline tap entered send")
            Outcome.Accepted
        })
        assertFalse(markers.has("job"))
    }

    @Test fun sendTimesOutWithoutRetry() = runTest {
        val planner = SendPlanner(Markers(), { true }, { 100L })
        assertEquals(Outcome.Unconfirmed, planner.run("job", 100L) {
            delay(20_001)
            fail("Send continued past its deadline")
            Outcome.Accepted
        })
    }

    @Test fun deduplicationAndCooldownAreScoped() {
        assertEquals(ExistingWorkPolicy.KEEP, sendPolicy())
        assertEquals(uniqueSendName("routine:a"), uniqueSendName("routine:b"))
        assertEquals(3, listOf("routine:a", PLAY_PAUSE, "dock").map(::uniqueSendName).toSet().size)
        assertTrue(inCooldown("routine:a", 10_099, 100))
        assertTrue(inCooldown("routine:a", 99, 100))
        assertFalse(inCooldown("routine:a", 100, 50_000))
        assertFalse(inCooldown("routine:a", 10_100, 100))
        assertFalse(inCooldown("routine:b", 100, null))
        assertFalse(inCooldown(PLAY_PAUSE, 100, 100))
        assertFalse(inCooldown("dock", 100, 100))
    }
}
