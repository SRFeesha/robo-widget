package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.ButtonSnapshot
import design.youcancallmeben.robowidget.core.Outcome
import design.youcancallmeben.robowidget.core.Toggle
import kotlinx.serialization.Serializable

@Serializable
internal data class WidgetState(val snapshot: ButtonSnapshot, val label: String) {
    companion object {
        fun sending(now: Long, label: String = "Sending") =
            WidgetState(ButtonSnapshot(ButtonSnapshot.TileState.SENDING, now), label)

        fun result(outcome: Outcome, now: Long, toggled: Toggle? = null): WidgetState {
            val label = when (outcome) {
                Outcome.Accepted -> "Sent"
                Outcome.Confirmed -> when (toggled) {
                    Toggle.PAUSE -> "Paused"
                    Toggle.RESUME -> "Resumed"
                    null -> "Docking"
                }
                Outcome.Unconfirmed -> "Check vacuum"
                is Outcome.Refused -> outcome.reason.takeIf { it.length <= 19 } ?: "Failed"
            }
            return WidgetState(outcome.toSnapshot(now), label)
        }
    }
}

private fun Outcome.toSnapshot(now: Long) = ButtonSnapshot(
    when (this) {
        Outcome.Accepted, Outcome.Confirmed -> ButtonSnapshot.TileState.SUCCEEDED
        else -> ButtonSnapshot.TileState.FAILED
    },
    now,
)
