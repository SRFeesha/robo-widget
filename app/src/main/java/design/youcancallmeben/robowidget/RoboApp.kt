package design.youcancallmeben.robowidget

import android.app.Application
import android.content.res.Configuration
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the drawing depends on. Colors are not here: the launcher fills those in. */
internal data class WidgetAppearance(val fontScale: Float, val densityDpi: Int) {
    companion object {
        fun from(config: Configuration) = WidgetAppearance(config.fontScale, config.densityDpi)
    }
}

class RoboApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var appearance: MutableStateFlow<WidgetAppearance>
    internal val widgetAppearance get() = appearance.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        appearance = MutableStateFlow(WidgetAppearance.from(resources.configuration))
        Graph.init(this, FlavorModule.createBackend())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val current = WidgetAppearance.from(newConfig)
        if (appearance.value == current) return
        appearance.value = current
        scope.launch { bestEffort { RoboWidget().updateAll(this@RoboApp) } }
    }
}
