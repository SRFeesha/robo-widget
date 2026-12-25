package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.Gateway
import design.youcancallmeben.robowidget.core.GatewayFactory
import design.youcancallmeben.robowidget.core.Outcome
import design.youcancallmeben.robowidget.core.Toggle
import design.youcancallmeben.robowidget.core.PlayPauseGuards
import design.youcancallmeben.robowidget.core.PlayPause
import design.youcancallmeben.robowidget.core.PublishGuard
import design.youcancallmeben.robowidget.core.Session
import design.youcancallmeben.robowidget.core.UserMessages
import kotlinx.coroutines.delay

/**
 * Demo gateway: in-memory, never opens a network connection. Four routines
 * with the real names; one accepts, one refuses, one stays unconfirmed, one is
 * slow. The fake vacuum starts out cleaning, so Play/Pause alternates, and
 * Dock leaves it with nothing running.
 */
class DemoVacuum {
    @Volatile private var status = CLEANING

    fun status() = status
    fun clean() { status = CLEANING }
    fun pause() { status = PAUSED }
    fun dock() { status = DOCKED }

    private companion object {
        val CLEANING = mapOf("state" to 5, "in_cleaning" to 1, "in_returning" to 0)
        val PAUSED = mapOf("state" to 10, "in_cleaning" to 1, "in_returning" to 0)
        val DOCKED = mapOf("state" to 8, "in_cleaning" to 0, "in_returning" to 0)
    }
}

class DemoGateway(private val vacuum: DemoVacuum) : Gateway {
    override suspend fun runRoutine(routineId: String, guard: PublishGuard): Outcome {
        val outcome = when (routineId) {
            DemoData.ID_ACCEPTED, DemoData.ID_SLOW -> Outcome.Accepted
            DemoData.ID_UNCONFIRMED -> Outcome.Unconfirmed
            else -> Outcome.Refused(UserMessages.FAILED_REFRESH)
        }
        if (!guard.publish {}) return Outcome.Refused(UserMessages.NOT_SENT)
        delay(if (routineId == DemoData.ID_SLOW) 6_000 else 800)
        if (outcome == Outcome.Accepted) vacuum.clean()
        return outcome
    }

    override suspend fun playPause(guards: PlayPauseGuards): Outcome {
        delay(400)
        val status = vacuum.status()
        val justSent = guards.justSent()
        return when (val choice = PlayPause.choose(status, justSent)) {
            PlayPause.Choice.NothingRunning -> Outcome.Refused(UserMessages.NOTHING_RUNNING)
            PlayPause.Choice.Pause ->
                PlayPause.afterPause(toggle(Toggle.PAUSE, guards, guards.pause, vacuum::pause), status, justSent)
            is PlayPause.Choice.Resume ->
                if (guards.justPaused()) Outcome.Confirmed.also { guards.chose(Toggle.PAUSE) }
                else toggle(Toggle.RESUME, guards, guards.resume, vacuum::clean)
        }
    }

    private suspend fun toggle(way: Toggle, guards: PlayPauseGuards, guard: PublishGuard, apply: () -> Unit): Outcome {
        guards.chose(way)
        delay(800)
        return send(guard, apply)
    }

    override suspend fun dock(guard: PublishGuard): Outcome {
        delay(1_200)
        return send(guard, vacuum::dock)
    }

    private suspend fun send(guard: PublishGuard, apply: () -> Unit): Outcome =
        if (guard.publish(apply)) Outcome.Confirmed else Outcome.Refused(UserMessages.NOT_SENT)
}

class DemoGatewayFactory : GatewayFactory {
    override fun create(session: Session): Gateway = DemoGateway(DemoData.vacuum)
}

/** Demo routine ids and names; ids are fake. */
object DemoData {
    const val ID_ACCEPTED = "demo-routine-accepted"
    const val ID_REFUSED = "demo-routine-refused"
    const val ID_UNCONFIRMED = "demo-routine-unconfirmed"
    const val ID_SLOW = "demo-routine-slow"

    val routines = listOf(
        ID_ACCEPTED to "VM corridor ",
        ID_REFUSED to "VM ⬆️ upstairs",
        ID_UNCONFIRMED to "VM 🚽 ",
        ID_SLOW to "VM 🧑‍🍳      ",
    )

    val vacuum = DemoVacuum()
}
