package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.DeviceInfo
import design.youcancallmeben.robowidget.core.Outcome
import design.youcancallmeben.robowidget.core.RateLimiter
import design.youcancallmeben.robowidget.core.RoborockCloud
import design.youcancallmeben.robowidget.core.SendAction
import design.youcancallmeben.robowidget.core.SendPlanner
import design.youcancallmeben.robowidget.core.Session
import design.youcancallmeben.robowidget.core.mergeRoutines
import java.text.DateFormat
import java.util.Date

class AppRepo(
    private val backend: FlavorBackend,
    private val settings: DataStoreSettings,
    private val secrets: SecretsBox,
    private val rateLimiter: RateLimiter,
    private val sendPlanner: SendPlanner,
) {
    fun session(): Session? = secrets.load()

    suspend fun sendCode(email: String): Result<Unit> = runCatching {
        if (!rateLimiter.tryAcquire(RateLimiter.Bucket.LOGIN)) {
            throw RoborockCloud.CloudError.RateLimited
        }
        backend.sendCode(email.trim())
    }

    suspend fun login(email: String, code: String): Result<Unit> = runCatching {
        if (!rateLimiter.tryAcquire(RateLimiter.Bucket.LOGIN)) {
            throw RoborockCloud.CloudError.RateLimited
        }
        val session = backend.login(email.trim(), code.trim())
        secrets.save(session)
    }

    suspend fun refresh(selected: DeviceInfo? = null): Result<String> = runCatching {
        settings.setRefreshNotice(null)
        val session = secrets.load() ?: throw RoborockCloud.CloudError.LoginExpired
        val vacuum = selected ?: run {
            if (!rateLimiter.tryAcquire(RateLimiter.Bucket.DEVICES)) throw RoborockCloud.CloudError.RateLimited
            val candidates = backend.vacuums(session)
            candidates.find { it.duid == session.duid } ?: when (candidates.size) {
                0 -> throw RoborockCloud.CloudError.Network("No compatible vacuum found.")
                1 -> candidates.single()
                else -> throw ChooseVacuum(candidates)
            }
        }
        val fresh = backend.routines(session, vacuum.duid)
        val merged = mergeRoutines(settings.currentRoutines(), fresh)
        settings.replaceRoutines(merged)
        val updated = session.copy(duid = vacuum.duid, localKey = vacuum.localKey, deviceName = vacuum.name)
        secrets.save(updated)
        "Routines refreshed."
    }

    /** The send path used by widget workers. Never retries, never sends twice. */
    suspend fun send(
        workId: String, tapTimeMs: Long, actionName: () -> String, repeatSafe: Boolean, send: SendAction,
    ): Outcome {
        val outcome = sendPlanner.run(workId, tapTimeMs, repeatSafe, send)
        bestEffort { recordAction(actionName(), outcome) }
        return outcome
    }

    private suspend fun recordAction(name: String, outcome: Outcome) {
        val text = when (outcome) {
            Outcome.Accepted -> "$name: sent. Roborock's cloud accepted it; check that the vacuum moved."
            Outcome.Confirmed -> "$name: confirmed by the vacuum."
            is Outcome.Refused -> "$name: ${outcome.reason.lowercase()}"
            Outcome.Unconfirmed -> "$name: not confirmed. Check the vacuum before trying again."
        }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
        settings.setLastAction("$text ($time)")
    }

    class ChooseVacuum(val devices: List<DeviceInfo>) : Exception()

    suspend fun logout() {
        secrets.clear()
        settings.clearAccountSettings()
    }
}


internal fun normalActionError(error: Throwable): String =
    (error as? RoborockCloud.CloudError)?.userMessage ?: when (error) {
        is java.io.IOException -> "Could not reach Roborock. Try again."
        else -> "Something went wrong. Try again."
    }
