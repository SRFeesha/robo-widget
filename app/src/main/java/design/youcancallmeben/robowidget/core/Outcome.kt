package design.youcancallmeben.robowidget.core

/** Result of one send attempt. See spec.md "Sending rules". */
sealed interface Outcome {
    /** Routine: Roborock's cloud replied success == true. */
    data object Accepted : Outcome

    /** Control command: the vacuum replied ok with our request id. */
    data object Confirmed : Outcome

    /** Clear refusal, or certainly never sent. `reason` is short, user-facing. */
    data class Refused(val reason: String) : Outcome

    /** It may have arrived: timeout, or connection lost after sending began. */
    data object Unconfirmed : Outcome
}
