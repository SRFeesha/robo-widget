package design.youcancallmeben.robowidget.core

import kotlinx.serialization.Serializable

/**
 * Widget tile state with a timestamp. Rendering computes the *effective* state
 * from the wall clock, so a killed process can never leave a button stuck:
 * Sending older than 30 s renders as "Check vacuum", success reverts to idle
 * after about 4 s, failure after about 60 s.
 */
@Serializable
data class ButtonSnapshot(val state: TileState, val since: Long) {
    enum class TileState { IDLE, SENDING, SUCCEEDED, FAILED }

    fun effective(now: Long): TileState = when (state) {
        TileState.SENDING -> if (now - since > 30_000) TileState.FAILED else state
        TileState.SUCCEEDED -> if (now - since > 4_000) TileState.IDLE else state
        TileState.FAILED -> if (now - since > 60_000) TileState.IDLE else state
        TileState.IDLE -> state
    }

    companion object {
        val IDLE = ButtonSnapshot(TileState.IDLE, 0)
    }
}

fun Outcome.toSnapshot(now: Long): ButtonSnapshot = when (this) {
    Outcome.Accepted, Outcome.Confirmed -> ButtonSnapshot(ButtonSnapshot.TileState.SUCCEEDED, now)
    is Outcome.Refused -> ButtonSnapshot(ButtonSnapshot.TileState.FAILED, now)
    Outcome.Unconfirmed -> ButtonSnapshot(ButtonSnapshot.TileState.FAILED, now)
}
