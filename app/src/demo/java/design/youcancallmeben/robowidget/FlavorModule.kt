package design.youcancallmeben.robowidget

/** Provided by each product flavor. */
object FlavorModule {
    fun createBackend(): FlavorBackend = DemoBackend()
}
