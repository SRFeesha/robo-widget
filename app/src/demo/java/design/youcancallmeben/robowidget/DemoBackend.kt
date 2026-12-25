package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.DeviceInfo
import design.youcancallmeben.robowidget.core.Session

/**
 * Demo backend: accepts any email and code, serves the four fake routines.
 * Never opens a network connection.
 */
class DemoBackend : FlavorBackend {
    override val requiresConnectivity = false
    override val gatewayFactory = DemoGatewayFactory()

    override suspend fun sendCode(email: String) = Unit

    override suspend fun login(email: String, code: String): Session {
        require(code.isNotBlank()) { "Enter the code from the email." }
        return Session(
            email = email,
            token = "demo-token",
            rriotU = "demoUser",
            rriotS = "demoSession",
            rriotH = "demoHmacKey",
            rriotK = "demoK",
            apiUrl = "https://demo.invalid",
            mqttUrl = "ssl://demo.invalid:8883",
            duid = "demo-duid",
            localKey = "0123456789abcdef",
            deviceName = "Demo Vacuum",
        )
    }

    override suspend fun vacuums(session: Session): List<DeviceInfo> = listOf(
        DeviceInfo(duid = "demo-duid", name = "Demo Vacuum", localKey = "0123456789abcdef", pv = "1.0", online = true),
    )

    override suspend fun routines(session: Session, duid: String): List<Pair<String, String>> = DemoData.routines
}
