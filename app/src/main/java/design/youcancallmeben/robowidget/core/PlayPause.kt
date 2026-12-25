package design.youcancallmeben.robowidget.core

/** Which way a Play/Pause tap went, decided from the status read at the tap. */
enum class Toggle { PAUSE, RESUME }

/** What may have been sent so recently that the vacuum's status may not show it yet. */
enum class LastSent { ROUTINE, RESUME, DOCK }

/** What the one Play/Pause key does, per spec.md rule 6. When in doubt, it pauses. */
object PlayPause {
    sealed interface Choice {
        data object Pause : Choice

        /** [command] continues the paused job and cannot start a new one. */
        data class Resume(val command: String) : Choice

        data object NothingRunning : Choice
    }

    private val resumableStates = setOf(2, 3, 10) // off the dock, idle, paused
    private val restingStates = setOf(2, 3, 8, 10, 100)

    /** After a routine or resume a tap only pauses; after a Dock it never resumes. */
    fun choose(status: Map<String, Int>, justSent: Set<LastSent>): Choice {
        val read = choose(status)
        return when {
            LastSent.ROUTINE in justSent || LastSent.RESUME in justSent -> Choice.Pause
            LastSent.DOCK in justSent && read is Choice.Resume -> Choice.Pause
            else -> read
        }
    }

    /** A routine just sent may still begin unless the pause reached a vacuum already cleaning. */
    fun afterPause(outcome: Outcome, status: Map<String, Int>, justSent: Set<LastSent>): Outcome {
        val cleaning = status["in_cleaning"] in 1..3 && status["state"]?.let { it !in restingStates } == true
        return if (LastSent.ROUTINE in justSent && outcome == Outcome.Confirmed && !cleaning) Outcome.Unconfirmed
        else outcome
    }

    /** [status] holds the integer fields of get_status; an unreadable or missing reply is empty. */
    fun choose(status: Map<String, Int>): Choice {
        val state = status["state"] ?: return Choice.Pause
        val cleaning = status["in_cleaning"] ?: return Choice.Pause
        val returning = status["in_returning"] ?: return Choice.Pause
        if (cleaning !in 0..3 || returning !in 0..1) return Choice.Pause
        if (cleaning == 0 && returning == 0) {
            return if (state in restingStates) Choice.NothingRunning else Choice.Pause
        }
        if (state !in resumableStates) return Choice.Pause
        if (returning == 1) return Choice.Resume("app_charge")
        return Choice.Resume(
            when (cleaning) {
                1 -> "app_start"
                2 -> "resume_zoned_clean"
                else -> "resume_segment_clean"
            },
        )
    }
}

/** The checks for each branch, applied only once the status read has picked one. */
class PlayPauseGuards(
    val pause: PublishGuard = PublishGuard.Allow,
    val resume: PublishGuard = PublishGuard.Allow,
    /** True right after a confirmed Pause, when a second tap must not undo it. */
    val justPaused: suspend () -> Boolean = { false },
    val chose: suspend (Toggle) -> Unit = {},
    val justSent: suspend () -> Set<LastSent> = { emptySet() },
)
