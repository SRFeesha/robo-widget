package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.DeviceInfo
import design.youcancallmeben.robowidget.core.GatewayFactory
import design.youcancallmeben.robowidget.core.Session

/**
 * Everything that differs between the `real` and `demo` flavors. The demo
 * backend never opens a network connection.
 */
interface FlavorBackend {
    val requiresConnectivity: Boolean get() = true
    val gatewayFactory: GatewayFactory

    /** Ask Roborock to email a one-time login code. */
    suspend fun sendCode(email: String)

    /** Exchange the emailed code for session secrets. */
    suspend fun login(email: String, code: String): Session

    /** Vacuums with pv == "1.0" on this account (user picks if several). */
    suspend fun vacuums(session: Session): List<DeviceInfo>

    /** Routines of one device: (id, original name). */
    suspend fun routines(session: Session, duid: String): List<Pair<String, String>>
}
