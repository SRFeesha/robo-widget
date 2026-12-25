package design.youcancallmeben.robowidget.core

/** One-shot send of a single command. Implementations never retry. */
fun interface SendAction {
    /** [journaled] is false when this send could not be recorded as attempted. */
    suspend fun send(journaled: Boolean): Outcome
}

/** Marks a work id as "network attempted", persisted before any network call. */
interface AttemptMarkers {
    suspend fun has(workId: String): Boolean
    suspend fun put(workId: String)
}

/**
 * The guarded send path, unit-testable without Android. Implements spec.md
 * rules 2 and 3:
 *
 *  - The "attempted" marker is committed before any network call. A worker that
 *    starts and finds its own marker died mid-send: report Unconfirmed, never
 *    send again (rule 2).
 *  - The tap time travels with the job. Starting more than 20 s after the tap
 *    means Doze or a reboot delayed us: refuse without sending (rule 3).
 *  - Dock and Play/Pause are the exception to rule 2: a marker that cannot be read
 *    or written does not stop them. They are told, and only Dock and the pause branch,
 *    which are harmless to repeat, may then send.
 *  - Connectivity is checked before sending; no network constraint is used on
 *    the work request, so a job that lands offline fails fast as Refused.
 */
class SendPlanner(
    private val markers: AttemptMarkers,
    private val hasConnectivity: suspend () -> Boolean,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    companion object {
        const val MAX_TAP_AGE_MS = 20_000L
    }

    suspend fun run(workId: String, tapTimeMs: Long, repeatSafe: Boolean = false, action: SendAction): Outcome {
        var journaled = true
        /** Null when the journal cannot be used and this command must not go without it. */
        suspend fun <T> journal(otherwise: T, access: suspend () -> T): T? = try {
            access()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            journaled = false
            otherwise.takeIf { repeatSafe }
        }
        val attempted = journal(false) { markers.has(workId) } ?: return Outcome.Refused(UserMessages.FAILED)
        if (attempted) return Outcome.Unconfirmed
        if (now() - tapTimeMs !in 0..MAX_TAP_AGE_MS) return Outcome.Refused(UserMessages.TOO_LATE)
        if (!hasConnectivity()) return Outcome.Refused(UserMessages.NO_INTERNET)
        journal(Unit) { markers.put(workId) } ?: return Outcome.Refused(UserMessages.FAILED)
        if (now() - tapTimeMs !in 0..MAX_TAP_AGE_MS) return Outcome.Refused(UserMessages.TOO_LATE)
        return kotlinx.coroutines.withTimeoutOrNull(20_000) {
            try {
                action.send(journaled)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Unconfirmed
            }
        } ?: Outcome.Unconfirmed
    }
}
