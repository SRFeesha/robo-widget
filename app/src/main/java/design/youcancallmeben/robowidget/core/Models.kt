package design.youcancallmeben.robowidget.core

import kotlinx.serialization.Serializable

/** Everything the app needs to send commands, encrypted at rest. */
@Serializable
data class Session(
    val email: String,
    val token: String,
    val rriotU: String,
    val rriotS: String,
    val rriotH: String,
    val rriotK: String,
    /** rriot.r.a — the API server; must be https. */
    val apiUrl: String,
    /** rriot.r.m — the MQTT broker; must be ssl. */
    val mqttUrl: String,
    /** Regional login server that issued the token. */
    val loginBaseUrl: String = "",
    val duid: String,
    val localKey: String,
    val deviceName: String,
) {
    init {
        require(apiUrl.startsWith("https://")) { "API server must be https" }
        require(mqttUrl.startsWith("ssl://")) { "MQTT server must be ssl" }
    }
}

/** One routine as shown in the app and on the widget. */
@Serializable
data class RoutineEntry(
    val id: String,
    val originalName: String,
    val label: String,
    val icon: String,
    val visible: Boolean = true,
    val order: Int = 0,
    val labelEdited: Boolean? = null,
    val iconEdited: Boolean? = null,
)

/** A device coming back from /v3/user/homes/{id}. */
data class DeviceInfo(
    val duid: String,
    val name: String,
    val localKey: String,
    val pv: String?,
    val online: Boolean?,
)

object UserMessages {
    const val NO_INTERNET = "No internet"
    const val LOG_IN = "Log in"
    const val NOT_SENT = "Not sent"
    const val NOTHING_RUNNING = "Nothing running"
    const val TOO_LATE = "Too late, tap again"
    const val FAILED = "Failed"
    const val FAILED_REFRESH = "Failed. Refresh routines or log in again."
    const val CHECK_VACUUM = "Check vacuum"
}
