package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.DeviceInfo
import design.youcancallmeben.robowidget.core.RoborockCloud
import design.youcancallmeben.robowidget.core.Session

/** Real backend: Roborock's regional servers, Hawk-signed API calls. */
class RealBackend(private val deviceIdentifier: suspend () -> String) : FlavorBackend {
    private val cloud by lazy {
        RoborockCloud(
            readChallenge = Graph.secrets::readChallenge,
            writeChallenge = Graph.secrets::writeChallenge,
            deviceIdentifier = deviceIdentifier,
        )
    }

    override val gatewayFactory = RealGatewayFactory(deviceIdentifier)

    override suspend fun sendCode(email: String) = cloud.sendCode(email)

    override suspend fun login(email: String, code: String): Session = cloud.login(email, code)

    override suspend fun vacuums(session: Session): List<DeviceInfo> =
        cloud.devices(session)

    override suspend fun routines(session: Session, duid: String): List<Pair<String, String>> =
        cloud.routines(session, duid)
}
