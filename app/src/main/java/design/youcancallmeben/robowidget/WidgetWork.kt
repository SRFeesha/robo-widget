package design.youcancallmeben.robowidget

import android.content.Context
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import design.youcancallmeben.robowidget.core.Gateway
import design.youcancallmeben.robowidget.core.Labels
import design.youcancallmeben.robowidget.core.Outcome
import design.youcancallmeben.robowidget.core.Toggle
import design.youcancallmeben.robowidget.core.SendAction
import design.youcancallmeben.robowidget.core.PlayPauseGuards
import design.youcancallmeben.robowidget.core.PublishGuard
import design.youcancallmeben.robowidget.core.SendRefused
import design.youcancallmeben.robowidget.core.LastSent
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import design.youcancallmeben.robowidget.core.UserMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

internal const val ROUTINE_PREFIX = "routine:"
internal const val PLAY_PAUSE = "playpause"
internal val targetParameter = ActionParameters.Key<String>("target")
private const val TAP = "tap"
private const val ORDER = "tap_order"
private const val BOOT = "tap_boot"
private const val RECORDED = "tap_recorded"
private const val PAUSE_ONLY = "pause_only"
/** Absent from jobs queued by other versions, whose targets this one must not guess at. */
private const val FORMAT = "play_pause_job"

private fun bootCount(context: Context) = android.provider.Settings.Global.getInt(
    context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1,
)
private const val TARGET = "target"

internal fun uniqueSendName(target: String): String =
    if (target.startsWith(ROUTINE_PREFIX)) "run-routine" else target

internal fun sendPolicy() = ExistingWorkPolicy.KEEP

internal fun inCooldown(target: String, tap: Long, acceptedAt: Long?): Boolean =
    target.startsWith(ROUTINE_PREFIX) && acceptedAt != null && tap - acceptedAt in -40_000 until 10_000

internal suspend fun bestEffort(action: suspend () -> Unit) {
    try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Widget presentation and history cannot veto a vacuum command.
    }
}

internal fun requestForTap(
    target: String, tap: Long, sequence: Long, boot: Int = -1, recorded: Boolean = true, pauseOnly: Boolean = false,
) =
    OneTimeWorkRequestBuilder<SendWorker>()
        .setInputData(workDataOf(
            TARGET to target, TAP to tap, ORDER to sequence, BOOT to boot, RECORDED to recorded,
            PAUSE_ONLY to pauseOnly, FORMAT to true,
        ))
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .build()

internal suspend fun recordWidgetTap(settings: DataStoreSettings, target: String, sequence: Long, boot: Int) {
    // Record even if WorkManager coalesces the tap.
    settings.recordTap(target, sequence, boot)
}

internal suspend fun mayQueueTap(target: String, record: suspend () -> Unit): Boolean = try {
    record()
    true
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    target == PLAY_PAUSE || target == "dock"
}

class TapWidgetAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val tap = System.currentTimeMillis()
        val sequence = android.os.SystemClock.elapsedRealtimeNanos()
        val boot = bootCount(context)
        val target = parameters[targetParameter] ?: return
        tapWidget(context, Graph.settings, target, tap, sequence, boot) {
            bestEffort { WorkManager.getInstance(context).enqueue(repaintAfter(61)).await() }
            bestEffort { RoboWidget().updateAll(context) }
        }
    }
}

private val queueing = Mutex()

/**
 * Records a tap and queues its send. A Play/Pause tap made while one is still being
 * sent waits for it and may only pause; only one tap waits.
 */
internal suspend fun tapWidget(
    context: Context, settings: DataStoreSettings, target: String, tap: Long, sequence: Long, boot: Int,
    lookUp: suspend (WorkManager, String) -> List<WorkInfo> = { manager, name ->
        manager.getWorkInfosForUniqueWorkFlow(name).first()
    },
    repaint: suspend () -> Unit,
) {
    // Before any wait: a resume or routine just leaving must already see this tap.
    settings.noteTap(target, sequence, boot)
    queueing.withLock {
        val manager = WorkManager.getInstance(context)
        val name = uniqueSendName(target)
        // A resume this tap cancelled may be over by now, and no longer found here:
        // cancelledAResume() still keeps the tap from resuming.
        var unknown = false
        val jobs = if (target != PLAY_PAUSE && target != "dock") emptyList()
            else try {
                lookUp(manager, name).filterNot { it.state.isFinished }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                unknown = true
                emptyList()
            }
        // Cut off and waiting for its rerun: it is not sending, and may not run for a while.
        val cutOff = jobs.any { it.state == WorkInfo.State.ENQUEUED && it.runAttemptCount > 0 }
        // Unable to look, a Play/Pause assumes one is sending: it waits its turn and only pauses.
        val behind = target == PLAY_PAUSE && !cutOff && (unknown || jobs.size == 1)
        val policy = when {
            cutOff -> ExistingWorkPolicy.REPLACE
            behind -> ExistingWorkPolicy.APPEND_OR_REPLACE
            else -> sendPolicy() // with one sending and one waiting, this ignores any further tap
        }
        val pauseOnly = target == PLAY_PAUSE && (cutOff || behind)
        submitTap(target, settings, repaint, { recordWidgetTap(settings, target, sequence, boot) }) { recorded ->
            val request = requestForTap(target, tap, sequence, boot, recorded, pauseOnly)
            manager.enqueueUniqueWork(name, policy, request).await()
        }
    }
}

/**
 * Queues the send, or says "Failed" when it may not go because the tap could not
 * be recorded. Dock and Play/Pause are queued anyway and told that it was not.
 */
internal suspend fun submitTap(
    target: String, settings: DataStoreSettings, repaint: suspend () -> Unit,
    record: suspend () -> Unit, queue: suspend (Boolean) -> Unit,
) {
    var recorded = false
    if (mayQueueTap(target) { record(); recorded = true }) {
        queue(recorded)
        return
    }
    val failed = Outcome.Refused(UserMessages.FAILED)
    bestEffort { settings.updateTile(target, WidgetState.result(failed, System.currentTimeMillis())) }
    repaint()
}

internal class SendServices(
    val settings: DataStoreSettings,
    val send: suspend (String, Long, () -> String, Boolean, SendAction) -> Outcome,
    val getGateway: () -> Gateway?,
    val repaint: suspend () -> Unit,
    val scheduleRepaint: suspend (Long) -> Unit,
    val now: () -> Long = System::currentTimeMillis,
)

class SendWorker internal constructor(
    context: Context,
    params: WorkerParameters,
    private val services: SendServices,
) : CoroutineWorker(context, params) {
    constructor(context: Context, params: WorkerParameters) : this(
        context, params,
        SendServices(
            Graph.settings, Graph.repo::send,
            { Graph.repo.session()?.takeIf { it.duid.isNotBlank() }?.let(Graph::gatewayFor) },
            { RoboWidget().updateAll(context) },
            { WorkManager.getInstance(context).enqueue(repaintAfter(it)).await() },
        ),
    )

    override suspend fun doWork(): Result {
        // Jobs queued by an earlier version are dropped, never replayed or reinterpreted.
        if (!inputData.getBoolean(FORMAT, false)) return Result.success()
        val target = inputData.getString(TARGET) ?: return Result.failure()
        val tap = inputData.getLong(TAP, 0)
        val sequence = inputData.getLong(ORDER, Long.MIN_VALUE)
        val boot = inputData.getInt(BOOT, -1)
        val recorded = inputData.getBoolean(RECORDED, false)
        val pauseOnly = inputData.getBoolean(PAUSE_ONLY, false)
        val settings = services.settings
        val routineId = target.takeIf { it.startsWith(ROUTINE_PREFIX) }?.removePrefix(ROUTINE_PREFIX)
        val routines = if (routineId == null) emptyList() else settings.currentRoutines()
        val routine = routineId?.let { key -> routines.find { it.id == key && it.visible } }
        // An unreadable journal skips the cooldown here; the send path then refuses the routine.
        val cooling = routineId != null && runCatching {
            !settings.has(id.toString()) && inCooldown(target, tap, settings.lastAcceptedAt(target))
        }.getOrDefault(false)
        if (cooling) return Result.success()
        var toggled: Toggle? = null
        var pauseSent = false
        var stopSentAt: Long? = null
        suspend fun showSending(label: String) {
            withTimeoutOrNull(400) {
                bestEffort { settings.updateTile(target, WidgetState.sending(System.currentTimeMillis(), label)) }
                bestEffort { services.scheduleRepaint(35) }
                bestEffort { services.repaint() }
            }
        }
        /** Rule 3, checked at the last moment before the command leaves. */
        fun late() = services.now() - tap !in 0..20_000L ||
            (boot != -1 && android.os.SystemClock.elapsedRealtimeNanos() - sequence !in 0..20_000_000_000L)
        fun now() = android.os.SystemClock.elapsedRealtimeNanos()
        var sending: DataStoreSettings.Sending? = null
        /** Noted as a routine, resume or Dock leaves, until its answer. */
        suspend fun leaving(kind: LastSent) {
            if (late()) throw SendRefused(UserMessages.TOO_LATE)
            sending = settings.leaving(kind, now(), boot)
        }
        fun PublishGuard.stopping() = PublishGuard { publish ->
            publish {
                val at = now()
                publish()
                stopSentAt = at
            }
        }
        val name = {
            when {
                routine != null -> Labels.displayName(routine, routines)
                routineId != null -> "Routine"
                toggled == Toggle.PAUSE -> "Pause"
                toggled == Toggle.RESUME -> "Resume"
                target == PLAY_PAUSE -> "Play/Pause"
                else -> "Dock"
            }
        }
        val inTime = PublishGuard { publish ->
            if (late()) throw SendRefused(UserMessages.TOO_LATE)
            publish()
            true
        }
        fun PublishGuard.thenInTime() = PublishGuard { publish ->
            publish {
                if (late()) throw SendRefused(UserMessages.TOO_LATE)
                publish()
            }
        }
        // A rerun never starts a routine, whatever the journal says: the first run may have sent it.
        val outcome = if (routineId != null && runAttemptCount > 0) Outcome.Unconfirmed
        else services.send(id.toString(), tap, name, target == PLAY_PAUSE || target == "dock") { journaled ->
            if (boot != -1 && boot != bootCount(applicationContext)) return@send Outcome.Refused(UserMessages.TOO_LATE)
            val gateway = services.getGateway() ?: return@send Outcome.Refused(UserMessages.LOG_IN)
            showSending(if (target == "dock") "Docking" else "Sending")
            if (System.currentTimeMillis() - tap !in 0..20_000L) return@send Outcome.Refused(UserMessages.TOO_LATE)
            var answer: Outcome? = null
            try {
                when {
                    target == "dock" -> gateway.dock { publish ->
                        leaving(LastSent.DOCK)
                        inTime.stopping().publish(publish)
                    }
                    target == PLAY_PAUSE -> gateway.playPause(
                        PlayPauseGuards(
                            pause = { publish -> inTime.stopping().publish { publish(); pauseSent = true } },
                            // Resuming is not harmless to repeat: it needs both records and a first run.
                            resume = if (recorded && journaled && runAttemptCount == 0) {
                                settings.resumeGuard(sequence, boot) { leaving(LastSent.RESUME) }.thenInTime()
                            } else PublishGuard { throw SendRefused(UserMessages.FAILED) },
                            // A tap that waited for another is treated like one right after a resume.
                            justSent = {
                                settings.justSent(sequence, boot) + listOfNotNull(
                                    LastSent.RESUME.takeIf { pauseOnly || settings.cancelledAResume(sequence, boot) },
                                )
                            },
                            justPaused = { settings.pausedJustBefore(sequence, boot) },
                            chose = {
                                toggled = it
                                showSending(if (it == Toggle.PAUSE) "Pausing" else "Resuming")
                            },
                        ),
                    )
                    routine != null -> gateway.runRoutine(
                        routine.id,
                        settings.routineGuard(sequence, boot) { leaving(LastSent.ROUTINE) }.thenInTime(),
                    )
                    else -> Outcome.Refused(UserMessages.FAILED_REFRESH)
                }.also { answer = it }
            } catch (refusal: SendRefused) {
                Outcome.Refused(refusal.reason).also { answer = it }
            } finally {
                // Also on the 20 s limit, where no answer means it may have arrived.
                sending?.let { open ->
                    withContext(NonCancellable) { settings.answered(open, now(), answer is Outcome.Refused) }
                }
            }
        }
        val success = outcome == Outcome.Accepted || outcome == Outcome.Confirmed
        if (outcome == Outcome.Confirmed) {
            if (pauseSent) bestEffort { settings.recordPause(now(), boot) }
            stopSentAt?.let { at -> bestEffort { settings.endStarts(at, boot) } }
        }
        bestEffort { settings.updateTile(target, WidgetState.result(outcome, System.currentTimeMillis(), toggled), outcome == Outcome.Accepted) }
        bestEffort { services.scheduleRepaint(if (success) 5 else 61) }
        bestEffort { services.repaint() }
        return Result.success()
    }
}

private fun repaintAfter(seconds: Long) = OneTimeWorkRequestBuilder<RepaintWorker>()
    .setInitialDelay(seconds, TimeUnit.SECONDS)
    .build()

class RepaintWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        bestEffort {
            if (Graph.settings.expireTiles(System.currentTimeMillis())) {
                WorkManager.getInstance(applicationContext).enqueue(repaintAfter(61)).await()
            }
        }
        bestEffort { RoboWidget().updateAll(applicationContext) }
        return Result.success()
    }
}
