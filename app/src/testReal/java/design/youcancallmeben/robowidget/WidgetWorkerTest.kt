package design.youcancallmeben.robowidget

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import design.youcancallmeben.robowidget.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WidgetWorkerTest {
    private lateinit var context: Context
    private lateinit var settings: DataStoreSettings
    private lateinit var services: SendServices
    private lateinit var factory: WorkerFactory
    private val pauses = AtomicInteger()
    private val routineEntered = CompletableDeferred<Unit>()
    private val releaseRoutine = CompletableDeferred<Unit>()
    private var repaintThrows = false
    private var toggle = Toggle.PAUSE
    private var offset = 0L
    private var stallBeforePublish = false
    private var waitingTarget: String? = null
    private val published = mutableListOf<String>()

    @Before fun init() {
        context = org.robolectric.RuntimeEnvironment.getApplication()
        val files = File(context.cacheDir, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        fun preferences(name: String) = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create {
            File(files, "$name.preferences_pb")
        }
        settings = DataStoreSettings(context, preferences("test"), preferences("attempts"), preferences("taps"))
        val planner = SendPlanner(settings, { true })
        val gateway = object : Gateway {
            override suspend fun runRoutine(routineId: String, guard: PublishGuard) = publish("routine:a", guard)
            override suspend fun dock(guard: PublishGuard) = publish("dock", guard)
            override suspend fun playPause(guards: PlayPauseGuards): Outcome {
                val way = toggle
                if (waitingTarget == PLAY_PAUSE) {
                    routineEntered.complete(Unit)
                    releaseRoutine.await()
                }
                guards.chose(way)
                return if (way == Toggle.PAUSE) publish("pause", guards.pause) else publish("resume", guards.resume)
            }

            private suspend fun publish(target: String, guard: PublishGuard): Outcome {
                if (target == waitingTarget) {
                    routineEntered.complete(Unit)
                    releaseRoutine.await()
                }
                if (stallBeforePublish) offset = 21_000
                if (!guard.publish {
                    published += target
                    if (target == "pause") pauses.incrementAndGet()
                }) return Outcome.Refused(UserMessages.NOT_SENT)
                return if (target.startsWith(ROUTINE_PREFIX)) Outcome.Accepted else Outcome.Confirmed
            }
        }
        services = SendServices(
            settings, { id, tap, _, repeatSafe, send -> planner.run(id, tap, repeatSafe, send) }, { gateway },
            { if (repaintThrows) error("fixture repaint failure") }, {}, { System.currentTimeMillis() + offset },
        )
        factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? =
                if (workerClassName == SendWorker::class.java.name) SendWorker(appContext, workerParameters, services) else null
        }
    }

    private fun worker(request: androidx.work.OneTimeWorkRequest): SendWorker =
        TestListenableWorkerBuilder<SendWorker>(context)
            .setId(request.id)
            .setInputData(request.workSpec.input)
            .setRunAttemptCount(0) // the builder would default to a rerun
            .setWorkerFactory(factory)
            .build()

    @Test fun restartedWorkerNeverSendsTwice() = runBlocking {
        val request = requestForTap(PLAY_PAUSE, System.currentTimeMillis(), 0)
        assertEquals(ListenableWorker.Result.success(), worker(request).doWork())
        assertEquals(ListenableWorker.Result.success(), worker(request).doWork())
        assertEquals(1, pauses.get())
        assertEquals("Check vacuum", settings.tiles.first().getValue(PLAY_PAUSE).label)
    }

    @Test fun aRerunNeverStartsARoutineWhateverTheJournalSays() = runBlocking {
        settings.replaceRoutines(listOf(RoutineEntry("a", "Fixture", "Fixture", "X")))
        // No marker: the journal alone would let this one go.
        val request = requestForTap("routine:a", System.currentTimeMillis(), 100)
        TestListenableWorkerBuilder<SendWorker>(context).setId(request.id).setInputData(request.workSpec.input)
            .setRunAttemptCount(1).setWorkerFactory(factory).build().doWork()
        assertTrue(published.isEmpty())
        assertEquals("Check vacuum", settings.tiles.first().getValue("routine:a").label)
    }

    @Test fun lateWorkerSendsNothing() = runBlocking {
        val request = requestForTap(PLAY_PAUSE, System.currentTimeMillis() - 21_000, 0)
        worker(request).doWork()
        assertEquals(0, pauses.get())
        assertEquals("Too late, tap again", settings.tiles.first().getValue(PLAY_PAUSE).label)
    }

    @Test fun tapWriteFailureQueuesOnlyPauseAndDock() = runBlocking {
        for (target in listOf(PLAY_PAUSE, "dock", "routine:a")) {
            assertEquals(target != "routine:a", mayQueueTap(target) { throw java.io.IOException() })
        }
    }

    @Test fun unwritablePresentationStoreDoesNotBlockEmergencyControls() = runBlocking {
        val broken = object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
            override val data = kotlinx.coroutines.flow.flow<androidx.datastore.preferences.core.Preferences> {
                throw java.io.IOException()
            }

            override suspend fun updateData(
                transform: suspend (androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences,
            ): androidx.datastore.preferences.core.Preferences = throw java.io.IOException()
        }
        val testFiles = File(context.cacheDir, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        fun fresh(name: String) = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create {
            File(testFiles, "$name.preferences_pb")
        }
        val isolatedSettings = DataStoreSettings(context, broken, fresh("attempts"), fresh("taps"))
        val planner = SendPlanner(isolatedSettings, { true })
        val isolated = SendServices(isolatedSettings, { id, tap, _, repeatSafe, send -> planner.run(id, tap, repeatSafe, send) },
            services.getGateway, {}, {})
        factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                SendWorker(appContext, workerParameters, isolated)
        }
        for (target in listOf(PLAY_PAUSE, "dock")) {
            val request = requestForTap(target, System.currentTimeMillis(), 0)
            worker(request).doWork()
            assertTrue(isolatedSettings.has(request.id.toString()))
        }
        assertEquals(listOf("pause", "dock"), published)
    }

    @Test fun historyUsesTheDisplayedRoutineName() = runBlocking {
        val routines = listOf(RoutineEntry("a", "VM 🚽", "", "🚽"), RoutineEntry("b", "VM corridor", "Corridor", "🧹"))
        settings.replaceRoutines(routines)
        var recorded: String? = null
        val capture = SendServices(
            settings, { _, _, name, _, action -> action.send(true).also { recorded = name() } },
            services.getGateway, {}, {},
        )
        val recordingFactory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                SendWorker(appContext, workerParameters, capture)
        }
        factory = recordingFactory
        worker(requestForTap("routine:a", System.currentTimeMillis(), 0)).doWork()
        assertEquals("Bathroom", recorded)
    }

    @Test fun repaintFailureCannotBlockPauseOrLoseItsOutcome() = runBlocking {
        repaintThrows = true
        worker(requestForTap(PLAY_PAUSE, System.currentTimeMillis(), 0)).doWork()
        assertEquals(1, pauses.get())
        assertEquals("Paused", settings.tiles.first().getValue(PLAY_PAUSE).label)
    }

    @Test fun keepsExistingRoutineWhilePauseStillSends() = runBlocking {
        waitingTarget = "routine:a"
        settings.replaceRoutines(listOf(RoutineEntry("a", "Fixture", "Fixture", "X")))
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setWorkerFactory(factory).build())
        val manager = WorkManager.getInstance(context)
        val tap = System.currentTimeMillis()
        val first = requestForTap("routine:a", tap, 0)
        val second = requestForTap("routine:a", tap, 0)
        val pause = requestForTap(PLAY_PAUSE, tap, 0)
        try {
            manager.enqueueUniqueWork(uniqueSendName("routine:a"), sendPolicy(), first).await()
            withTimeout(5_000) { routineEntered.await() }
            manager.enqueueUniqueWork(uniqueSendName("routine:a"), sendPolicy(), second).await()
            manager.enqueueUniqueWork(uniqueSendName(PLAY_PAUSE), sendPolicy(), pause).await()
            withTimeout(5_000) {
                manager.getWorkInfoByIdFlow(pause.id).first { it?.state == WorkInfo.State.SUCCEEDED }
            }
            assertNull(manager.getWorkInfoById(second.id).get(5, TimeUnit.SECONDS))
            assertEquals(WorkInfo.State.RUNNING, manager.getWorkInfoById(first.id).get(5, TimeUnit.SECONDS)?.state)
            assertEquals(1, pauses.get())
        } finally {
            releaseRoutine.complete(Unit)
        }
    }

    @Test fun dockBlocksRoutineWaitingToPublish() = runBlocking { supersedesRoutine("dock") }

    @Test fun playPauseBlocksRoutineWaitingToPublish() = runBlocking { supersedesRoutine(PLAY_PAUSE) }

    private suspend fun supersedesRoutine(stop: String) = coroutineScope {
        waitingTarget = "routine:a"
        settings.replaceRoutines(listOf(RoutineEntry("a", "Fixture", "Fixture", "X")))
        val tap = System.currentTimeMillis()
        val routine = async { worker(requestForTap("routine:a", tap, 100)).doWork() }
        withTimeout(5_000) { routineEntered.await() }
        recordWidgetTap(settings, stop, 101, -1)
        worker(requestForTap(stop, tap, 101)).doWork()
        releaseRoutine.complete(Unit)
        routine.await()
        assertEquals(listOf(if (stop == PLAY_PAUSE) "pause" else stop), published)
        assertEquals("Not sent", settings.tiles.first().getValue("routine:a").label)
    }

    @Test fun anotherRoutineTapDoesNotCancelTheFirst() = runBlocking {
        waitingTarget = "routine:a"
        settings.replaceRoutines(listOf(RoutineEntry("a", "Fixture", "Fixture", "X")))
        val first = async { worker(requestForTap("routine:a", System.currentTimeMillis(), 100)).doWork() }
        withTimeout(5_000) { routineEntered.await() }
        recordWidgetTap(settings, "routine:b", 101, -1)
        releaseRoutine.complete(Unit)
        first.await()
        assertEquals(listOf("routine:a"), published)
    }

    @Test fun routineDeadlineAfterConnection() = runBlocking { assertLate("routine:a") }
    @Test fun pauseDeadlineAfterConnection() = runBlocking { assertLate(PLAY_PAUSE) }
    @Test fun resumeDeadlineAfterConnection() = runBlocking { toggle = Toggle.RESUME; assertLate(PLAY_PAUSE) }
    @Test fun dockDeadlineAfterConnection() = runBlocking { assertLate("dock") }

    private suspend fun assertLate(target: String) {
        settings.replaceRoutines(listOf(RoutineEntry("a", "Fixture", "Fixture", "X")))
        stallBeforePublish = true
        worker(requestForTap(target, System.currentTimeMillis(), 100)).doWork()
        assertTrue("$target escaped the deadline", published.isEmpty())
        assertEquals("Too late, tap again", settings.tiles.first().getValue(target).label)
    }

    @Test fun resumeWorkerPassesTheInterruptionGuardToItsGateway() = runBlocking {
        toggle = Toggle.RESUME
        waitingTarget = PLAY_PAUSE
        val tap = System.currentTimeMillis()
        val resume = async { worker(requestForTap(PLAY_PAUSE, tap, 100)).doWork() }
        withTimeout(5_000) { routineEntered.await() }
        recordWidgetTap(settings, "dock", 101, -1)
        releaseRoutine.complete(Unit)
        resume.await()
        assertTrue(published.isEmpty())
        assertEquals("Not sent", settings.tiles.first().getValue(PLAY_PAUSE).label)
    }

    @Test fun expiresOldTilesWithoutOverwritingNewOnes() = runBlocking {
        settings.updateTile("pause", WidgetState.result(Outcome.Confirmed, 1, Toggle.PAUSE))
        settings.updateTile("resume", WidgetState.result(Outcome.Refused("Failed"), 100))
        settings.updateTile("dock", WidgetState.sending(1))
        val current = WidgetState.sending(70_000)
        settings.updateTile("pause", current)
        settings.updateTile("routine:a", WidgetState.result(Outcome.Accepted, 60_000))
        assertTrue(settings.expireTiles(71_000))
        val tiles = settings.tiles.first()
        assertEquals(current, tiles["pause"])
        assertNull(tiles["resume"])
        assertNull(tiles["routine:a"])
        assertEquals("Check vacuum", tiles.getValue("dock").label)
        assertEquals(71_000L, tiles.getValue("dock").snapshot.since)
    }

    @Test fun resumeThenDockDoesNotPublishActuation() = runBlocking { interruptResume("dock") }

    @Test fun resumeThenPlayPauseDoesNotPublishActuation() = runBlocking { interruptResume(PLAY_PAUSE) }

    private suspend fun interruptResume(target: String) {
        val readStatus = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val broker = FakeMqtt { method, id ->
            if (method == "get_status") buildJsonObject {
                put("id", id)
                put("result", buildJsonObject { put("state", 2); put("in_cleaning", 1); put("in_returning", 0) })
            } else okReply(id)
        }
        val real = RealGateway(fixtureSession(), RoborockCloud(deviceIdentifier = { "fixture" }), MqttTransport(fixtureSession()) { broker })
        val guard = PublishGuard { publish ->
            readStatus.complete(Unit)
            proceed.await()
            settings.resumeGuard(100, 4).publish(publish)
        }
        coroutineScope {
            val resume = async { real.playPause(PlayPauseGuards(resume = guard)) }
            readStatus.await()
            recordWidgetTap(settings, target, 101, 4)
            proceed.complete(Unit)
            val outcome = resume.await()
            assertEquals(listOf("get_status"), broker.commands)
            assertEquals(Outcome.Refused("Not sent"), outcome)
            assertEquals(1, broker.events.count { it == "connect" })
        }
    }

    private class Broken(
        private val readable: Boolean,
        private val behind: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>,
    ) : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> {
        override val data get() = if (readable) behind.data else
            kotlinx.coroutines.flow.flow<androidx.datastore.preferences.core.Preferences> { throw java.io.IOException() }

        override suspend fun updateData(
            transform: suspend (androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences,
        ): androidx.datastore.preferences.core.Preferences = throw java.io.IOException()
    }

    /** Rebuilds the fixture with one journal that cannot be written. */
    private suspend fun breakJournal(attemptsBroken: Boolean, readable: Boolean = true) {
        val files = File(context.cacheDir, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        fun fresh(name: String) = androidx.datastore.preferences.core.PreferenceDataStoreFactory.create {
            File(files, "$name.preferences_pb")
        }
        val attempts = fresh("attempts")
        val taps = fresh("taps")
        settings = DataStoreSettings(
            context, fresh("main"),
            if (attemptsBroken) Broken(readable, attempts) else attempts,
            if (attemptsBroken) taps else Broken(readable, taps),
        )
        val planner = SendPlanner(settings, { true })
        services = SendServices(
            settings, { id, tap, _, repeatSafe, send -> planner.run(id, tap, repeatSafe, send) },
            services.getGateway, {}, {}, services.now,
        )
        settings.replaceRoutines(listOf(RoutineEntry("a", "Fixture", "Fixture", "X")))
    }

    @Test fun dockWhoseTapCannotBeWrittenStillStopsAWaitingRoutine() = runBlocking {
        dockWithUnwritableTapStillStops("routine:a")
    }

    @Test fun dockWhoseTapCannotBeWrittenStillStopsAWaitingResume() = runBlocking {
        toggle = Toggle.RESUME
        dockWithUnwritableTapStillStops(PLAY_PAUSE)
    }

    private suspend fun dockWithUnwritableTapStillStops(target: String) = coroutineScope {
        breakJournal(attemptsBroken = false)
        waitingTarget = target
        val tap = System.currentTimeMillis()
        val waiting = async { worker(requestForTap(target, tap, 100)).doWork() }
        withTimeout(5_000) { routineEntered.await() }
        assertTrue(mayQueueTap("dock") { recordWidgetTap(settings, "dock", 101, -1) })
        worker(requestForTap("dock", tap, 101)).doWork()
        releaseRoutine.complete(Unit)
        waiting.await()
        assertEquals(listOf("dock"), published)
        assertEquals("Not sent", settings.tiles.first().getValue(target).label)
    }

    @Test fun pauseAndDockSendWithoutAnAttemptMarkerButNothingElseDoes() = runBlocking {
        for (readable in listOf(true, false)) {
            published.clear()
            breakJournal(attemptsBroken = true, readable = readable)
            toggle = Toggle.PAUSE
            for (target in listOf(PLAY_PAUSE, "dock", "routine:a")) {
                worker(requestForTap(target, System.currentTimeMillis(), 100)).doWork()
            }
            assertEquals("Failed", settings.tiles.first().getValue("routine:a").label)
            toggle = Toggle.RESUME
            worker(requestForTap(PLAY_PAUSE, System.currentTimeMillis(), 100)).doWork()
            assertEquals("Failed", settings.tiles.first().getValue(PLAY_PAUSE).label)
            assertEquals(listOf("pause", "dock"), published)
        }
    }

    @Test fun aLateTapWithoutAnAttemptMarkerStillSendsNothing() = runBlocking {
        breakJournal(attemptsBroken = true)
        worker(requestForTap("dock", System.currentTimeMillis() - 21_000, 100)).doWork()
        assertTrue(published.isEmpty())
    }

    @Test fun aTapThatCannotBeRecordedShowsFailedAndQueuesNothing() = runBlocking {
        breakJournal(attemptsBroken = false)
        val queued = mutableListOf<String>()
        for (target in listOf("routine:a", PLAY_PAUSE, "dock")) {
            submitTap(target, settings, {}, { recordWidgetTap(settings, target, 1, -1) }) { recorded ->
                assertFalse(recorded)
                queued += target
            }
        }
        assertEquals(listOf(PLAY_PAUSE, "dock"), queued)
        val tiles = settings.tiles.first()
        assertEquals("Failed", tiles.getValue("routine:a").label)
    }

    @Test fun aJobQueuedByThePreviousVersionIsDroppedNotReplayed() = runBlocking {
        val old = androidx.work.OneTimeWorkRequestBuilder<SendWorker>()
            .setInputData(androidx.work.workDataOf("target" to "resume", "tap" to System.currentTimeMillis(), "separate_send_journal" to true))
            .build()
        assertEquals(ListenableWorker.Result.success(), worker(old).doWork())
        assertTrue(published.isEmpty())
        assertTrue(settings.tiles.first().isEmpty())
    }
}
