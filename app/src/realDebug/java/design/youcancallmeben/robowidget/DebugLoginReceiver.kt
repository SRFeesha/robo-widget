package design.youcancallmeben.robowidget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import design.youcancallmeben.robowidget.core.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URI

/** Explicit shell-only handoff. Release and demo variants have no receiver. */
class DebugLoginReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val ordered = isOrderedBroadcast
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (ordered) pending.resultCode = 0
                val imported = importDebugLogin(File(app.filesDir, "login-import.json"), Graph.secrets::save)
                if (!imported) return@launch
                if (ordered) pending.resultCode = 1

                val refresh = withTimeoutOrNull(7_500) {
                    Graph.repo.refresh()
                } ?: Result.failure(java.net.SocketTimeoutException())
                bestEffort {
                    val error = refresh.exceptionOrNull()
                    Graph.settings.setRefreshNotice(
                        if (error == null) null else normalActionError(error),
                    )
                }
                bestEffort { withTimeoutOrNull(500) { RoboWidget().updateAll(app) } }
            } finally {
                pending.finish()
            }
        }
    }
}

internal fun importDebugLogin(file: File, save: (Session) -> Unit): Boolean {
    return try {
        val bytes = file.inputStream().use { source ->
            val size = source.channel.size()
            require(size in 1..32_768)
            ByteArray(size.toInt()).also {
                java.io.DataInputStream(source).readFully(it)
                require(source.read() == -1)
            }
        }
        val session = Json.decodeFromString<Session>(bytes.decodeToString(throwOnInvalidSequence = true))
        require(session.hasValidImportFields())
        save(session)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    } finally {
        file.delete()
    }
}

private fun Session.hasValidImportFields(): Boolean =
    listOf(token, rriotU, rriotS, rriotH, rriotK, duid).all { it.isNotBlank() && it.none(Char::isISOControl) } &&
        localKey.toByteArray().size == 16 &&
        validHost(apiUrl, "https") && validHost(mqttUrl, "ssl") && validHost(loginBaseUrl, "https")

private fun validHost(url: String, scheme: String): Boolean {
    val parsed = URI(url)
    return parsed.scheme == scheme && parsed.host != null && parsed.userInfo == null &&
        parsed.query == null && parsed.fragment == null && parsed.port in -1..65535
}
