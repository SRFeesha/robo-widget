package design.youcancallmeben.robowidget.core

/**
 * What a button tap ultimately calls. `real` talks to Roborock's cloud;
 * `demo` is an in-memory fake that never opens a network connection.
 */
interface Gateway {
    /** Start a routine by id. Accepted = the cloud replied success == true. */
    suspend fun runRoutine(routineId: String, guard: PublishGuard = PublishGuard.Allow): Outcome

    /**
     * Read the status once, then send at most one command: resume a paused job, or pause.
     * Confirmed also covers a second tap right after a Pause, which sends nothing.
     */
    suspend fun playPause(guards: PlayPauseGuards = PlayPauseGuards()): Outcome

    /** Return to dock. */
    suspend fun dock(guard: PublishGuard = PublishGuard.Allow): Outcome
}

interface GatewayFactory {
    fun create(session: Session): Gateway
}
