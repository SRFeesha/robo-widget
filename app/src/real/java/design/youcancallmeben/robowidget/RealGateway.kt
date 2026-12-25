package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.Gateway
import design.youcancallmeben.robowidget.core.GatewayFactory
import design.youcancallmeben.robowidget.core.MqttTransport
import design.youcancallmeben.robowidget.core.PlayPauseGuards
import design.youcancallmeben.robowidget.core.PublishGuard
import design.youcancallmeben.robowidget.core.RoborockCloud
import design.youcancallmeben.robowidget.core.Session

/** Routines via the cloud HTTP API, controls via cloud MQTT. */
class RealGateway(
    private val session: Session,
    private val cloud: RoborockCloud,
    private val transport: MqttTransport = MqttTransport(session),
) : Gateway {
    override suspend fun runRoutine(routineId: String, guard: PublishGuard) = cloud.runRoutine(session, routineId, guard)
    override suspend fun playPause(guards: PlayPauseGuards) = transport.playPause(guards)
    override suspend fun dock(guard: PublishGuard) = transport.exchange("app_charge", guard)
}

class RealGatewayFactory(private val deviceIdentifier: suspend () -> String) : GatewayFactory {
    override fun create(session: Session): Gateway = RealGateway(session, RoborockCloud(deviceIdentifier = deviceIdentifier))
}
