package design.youcancallmeben.robowidget

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import design.youcancallmeben.robowidget.core.RateLimiter
import design.youcancallmeben.robowidget.core.SendPlanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


class AndroidConnectivity(private val context: Context) {
    suspend fun hasConnectivity(): Boolean = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return@withContext false
        val caps = cm.getNetworkCapabilities(network) ?: return@withContext false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

/**
 * Manual dependency graph, one per process. `backend` comes from the product
 * flavor (real = Roborock cloud, demo = fake).
 */
object Graph {
    private lateinit var app: RoboApp
    lateinit var repo: AppRepo
        private set
    lateinit var backend: FlavorBackend
        private set

    val settings: DataStoreSettings by lazy { DataStoreSettings(app) }
    val secrets: SecretsBox by lazy { SecretsBox(app) }

    fun init(application: RoboApp, flavorBackend: FlavorBackend) {
        app = application
        backend = flavorBackend
        val markers = settings
        val connectivity = AndroidConnectivity(app)
        val sendPlanner = SendPlanner(markers, { !backend.requiresConnectivity || connectivity.hasConnectivity() })
        repo = AppRepo(backend, settings, secrets, RateLimiter(settings), sendPlanner)
    }

    fun gatewayFor(session: design.youcancallmeben.robowidget.core.Session) =
        backend.gatewayFactory.create(session)

    internal val widgetAppearance get() = app.widgetAppearance

    fun context(): Context = app
}
