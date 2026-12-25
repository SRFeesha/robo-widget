package design.youcancallmeben.robowidget

/** Provided by each product flavor. */
object FlavorModule {
    fun createBackend(): FlavorBackend = RealBackend { Graph.secrets.deviceIdentifier() }
}
