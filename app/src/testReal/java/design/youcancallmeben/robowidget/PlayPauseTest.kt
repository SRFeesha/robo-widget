package design.youcancallmeben.robowidget

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.testing.TestListenableWorkerBuilder
import design.youcancallmeben.robowidget.core.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.util.Collections
import kotlin.concurrent.thread

/** Play/Pause from the worker down to the bytes, against a loopback broker speaking to real Paho. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PlayPauseTest {
    private val context: Context get() = org.robolectric.RuntimeEnvironment.getApplication()
    private val certificate = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
    private val server = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        .sslContext().serverSocketFactory.createServerSocket(0, 8, InetAddress.getLoopbackAddress())
    private val session = fixtureSession().copy(mqttUrl = "ssl://localhost:${server.localPort}")
    private lateinit var settings: DataStoreSettings
    private lateinit var factory: WorkerFactory

    /** Every request the vacuum received, in order. */
    private val received = Collections.synchronizedList(mutableListOf<String>())
    /** The get_status reply: a result object, any other text to send as is, or null for silence. */
    @Volatile private var status: String? = null
    @Volatile private var onStatus: () -> Unit = {}
    @Volatile private var offset = 0L
    /** Holds back the reply to this request until [release] opens. */
    @Volatile private var held: String? = null
    private val release = java.util.concurrent.CountDownLatch(1)
    private var routinesSent = 0
    /** The vacuum answers this command with a clear refusal. */
    @Volatile private var refused: String? = null
    /** Holds back Roborock's answer to a routine that has already left. */
    @Volatile private var cloud: kotlinx.coroutines.CompletableDeferred<Unit>? = null
    private var routineAnswer: Outcome = Outcome.Accepted
    /** The next job is cut off: WorkManager puts it back to wait for a rerun. */
    private var cutOff = false
    /** Runs once, while the next write to the tap store is under way. */
    @Volatile private var duringTapWrite: (() -> Unit)? = null
    private lateinit var stores: List<androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>>

    @Before fun start() {
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                thread(isDaemon = true) { runCatching { socket.use(::serve) } }
            }
        }
        use()
    }

    @After fun stop() {
        release.countDown()
        server.close()
    }

    private fun use(breakAttempts: Boolean = false, breakTaps: Boolean = false) {
        val files = File(context.cacheDir, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
        fun fresh(name: String) = PreferenceDataStoreFactory.create { File(files, "$name.preferences_pb") }
        fun broken() = object :
            androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> by fresh("broken") {
            override suspend fun updateData(
                transform: suspend (androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences,
            ): androidx.datastore.preferences.core.Preferences = throw java.io.IOException()
        }
        val taps = if (breakTaps) broken() else fresh("taps")
        val hooked = object : androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences> by taps {
            override suspend fun updateData(
                transform: suspend (androidx.datastore.preferences.core.Preferences) -> androidx.datastore.preferences.core.Preferences,
            ) = run {
                duringTapWrite?.also { duringTapWrite = null }?.invoke()
                taps.updateData(transform)
            }
        }
        stores = listOf(fresh("main"), if (breakAttempts) broken() else fresh("attempts"), hooked)
        open()
    }

    /** A new process over the same files: everything held in memory is gone. */
    private fun open() {
        settings = DataStoreSettings(context, stores[0], stores[1], stores[2])
        runBlocking { settings.replaceRoutines(listOf(RoutineEntry("a", "Fixture", "Fixture", "X"))) }
        val planner = SendPlanner(settings, { true })
        val tls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build().sslSocketFactory()
        val real = RealGateway(session, RoborockCloud(deviceIdentifier = { "fixture" }), MqttTransport(session, tls))
        val gateway = object : Gateway by real {
            override suspend fun runRoutine(routineId: String, guard: PublishGuard) =
                if (guard.publish { routinesSent++ }) {
                    cloud?.await()
                    routineAnswer
                } else Outcome.Refused(UserMessages.NOT_SENT)
        }
        val services = SendServices(
            settings, { id, tap, _, repeatSafe, send -> planner.run(id, tap, repeatSafe, send) },
            { gateway }, {}, {}, { System.currentTimeMillis() + offset },
        )
        factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker =
                if (cutOff) {
                    cutOff = false
                    object : androidx.work.CoroutineWorker(appContext, workerParameters) {
                        override suspend fun doWork() = Result.retry()
                    }
                } else SendWorker(appContext, workerParameters, services)
        }
    }

    private fun request(recorded: Boolean = true, target: String = PLAY_PAUSE, boot: Int = -1) = requestForTap(
        target, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos(), boot, recorded,
    )

    private fun run(request: OneTimeWorkRequest = request(), attempt: Int = 0): String = runBlocking {
        TestListenableWorkerBuilder<SendWorker>(context).setId(request.id).setInputData(request.workSpec.input)
            .setRunAttemptCount(attempt).setWorkerFactory(factory).build().doWork()
        settings.tiles.first()[request.workSpec.input.getString("target")]?.label.orEmpty()
    }

    private fun vacuum(state: Int, cleaning: Int, returning: Int) {
        status = """[{"state":$state,"in_cleaning":$cleaning,"in_returning":$returning}]"""
    }

    private fun tap(label: String, vararg requests: String, request: OneTimeWorkRequest = request(), attempt: Int = 0) {
        received.clear()
        assertEquals("status $status", label, run(request, attempt))
        // The broker reads the command on its own thread; wait for it, then check nothing extra came.
        val end = System.currentTimeMillis() + 2_000
        while (received.size < requests.size && System.currentTimeMillis() < end) Thread.sleep(10)
        assertEquals("status $status", requests.toList(), received.toList())
    }

    private fun advance(millis: Long) = ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(millis))

    private fun startRoutine() {
        val before = routinesSent
        assertEquals("Sent", run(request(target = "routine:a")))
        assertEquals(before + 1, routinesSent)
        advance(1)
    }

    private fun dock() {
        advance(1)
        tap("Docking", "app_charge", request = request(target = "dock"))
    }

    private fun laterTap(target: String) = runBlocking {
        recordWidgetTap(settings, target, android.os.SystemClock.elapsedRealtimeNanos() + 1, -1)
    }

    @Test fun cleaningAndReturningPause() {
        vacuum(5, 1, 0); tap("Paused", "get_status", "app_pause")
        vacuum(6, 0, 1); tap("Paused", "get_status", "app_pause")
        vacuum(11, 3, 0); tap("Paused", "get_status", "app_pause")
    }

    @Test fun eachPausedJobGetsItsOwnResume() {
        for ((job, command) in listOf(
            Triple(10, 1, 0) to "app_start", Triple(3, 2, 0) to "resume_zoned_clean",
            Triple(2, 3, 0) to "resume_segment_clean", Triple(10, 0, 1) to "app_charge",
        )) {
            use()
            vacuum(job.first, job.second, job.third)
            tap("Resumed", "get_status", command)
        }
    }

    @Test fun nothingRunningSendsNothingOnlyWhenCertain() {
        for (state in listOf(2, 3, 8, 10, 100)) {
            vacuum(state, 0, 0); tap("Nothing running", "get_status")
        }
    }

    @Test fun everyDoubtfulStatusPauses() {
        for (reply in listOf(
            """[{"state":8,"in_cleaning":1,"in_returning":0}]""", // on the dock with a job pending
            """[{"state":42,"in_cleaning":1,"in_returning":0}]""",
            """[{"state":42,"in_cleaning":0,"in_returning":0}]""",
            """[{"state":10,"in_cleaning":7,"in_returning":0}]""",
            """[{"state":10,"in_cleaning":1,"in_returning":5}]""",
            """[{"state":10,"in_returning":0}]""",
            """[{"state":10,"in_cleaning":1}]""",
            """[{"in_cleaning":1,"in_returning":0}]""",
            """[{"state":"paused","in_cleaning":1,"in_returning":0}]""",
            "[]", "\"unknown_method\"", "\"ok\"",
        )) {
            status = reply; tap("Paused", "get_status", "app_pause")
        }
    }

    @Test fun noStatusReplyPausesAfterThreeSeconds() {
        status = null
        val started = System.currentTimeMillis()
        tap("Paused", "get_status", "app_pause")
        assertTrue(System.currentTimeMillis() - started in 2_900..8_000)
    }

    @Test fun aSecondTapRightAfterAPauseDoesNotResume() {
        vacuum(5, 1, 0); tap("Paused", "get_status", "app_pause")
        vacuum(10, 1, 0); advance(2_900); tap("Paused", "get_status")
        // The repeat does not restart the three seconds.
        advance(200)
        tap("Resumed", "get_status", "app_start")
    }

    @Test fun aTapRightAfterAResumePausesEvenIfTheStatusHasNotChanged() {
        vacuum(10, 1, 0); tap("Resumed", "get_status", "app_start")
        tap("Paused", "get_status", "app_pause")
    }

    @Test fun aRoutineStartedOverAnOldPausedJobIsPaused() {
        startRoutine()
        // The status still shows the old job, so the routine may still begin.
        vacuum(10, 1, 0); tap("Check vacuum", "get_status", "app_pause")
        advance(3_100); tap("Check vacuum", "get_status", "app_pause")
    }

    @Test fun pausedIsOnlyClaimedAfterARoutineThatWasSeenCleaning() {
        startRoutine()
        for ((state, cleaning) in listOf(10 to 1, 8 to 1, 2 to 3, 3 to 2, 100 to 1, 5 to 0)) {
            vacuum(state, cleaning, 0); tap("Check vacuum", "get_status", "app_pause")
        }
        status = null; tap("Check vacuum", "get_status", "app_pause")
        vacuum(5, 1, 0); tap("Paused", "get_status", "app_pause")
        // Seen and paused: the start is over.
        advance(3_100); vacuum(10, 1, 0); tap("Resumed", "get_status", "app_start")
    }

    @Test fun rightAfterDockATapNeverResumes() {
        dock()
        vacuum(10, 3, 0); advance(1_000); tap("Paused", "get_status", "app_pause")
        advance(3_100); tap("Paused", "get_status", "app_pause")
        vacuum(8, 0, 0); tap("Nothing running", "get_status")
        vacuum(10, 3, 0); advance(10_000); tap("Resumed", "get_status", "resume_segment_clean")
    }

    @Test fun aRoutineCountsUntilTenSecondsAfterRoborockAnswers() {
        cloud = kotlinx.coroutines.CompletableDeferred()
        val routine = sendInBackground("routine:a") { routinesSent == 1 }
        advance(11_000)
        vacuum(8, 0, 0); tap("Check vacuum", "get_status", "app_pause")
        // A confirmed Dock does not end a routine whose answer is still open.
        dock()
        vacuum(8, 0, 0); tap("Check vacuum", "get_status", "app_pause")
        cloud!!.complete(Unit); routine.join()
        advance(9_900); tap("Check vacuum", "get_status", "app_pause")
        advance(200); tap("Nothing running", "get_status")
    }

    @Test fun aResumeCountsUntilTenSecondsAfterItsAnswer() {
        held = "app_start"
        vacuum(10, 1, 0)
        val resume = sendInBackground(PLAY_PAUSE) { "app_start" in received }
        advance(8_000)
        release.countDown(); resume.join()
        advance(9_000); tap("Paused", "get_status", "app_pause")
    }

    @Test fun aClearRefusalDoesNotCountAsSent() {
        refused = "app_charge"; advance(1); tap("Failed", "app_charge", request = request(target = "dock"))
        refused = "app_start"; vacuum(10, 1, 0); tap("Failed", "get_status", "app_start")
        refused = null; tap("Resumed", "get_status", "app_start")
    }

    @Test fun aRefusedRoutineLeavesTheEarlierOneCounting() {
        startRoutine()
        routineAnswer = Outcome.Refused(UserMessages.FAILED)
        advance(5_000); run(request(target = "routine:b"))
        vacuum(10, 1, 0); tap("Check vacuum", "get_status", "app_pause")
        advance(6_000); tap("Resumed", "get_status", "app_start")
    }

    @Test fun aCutOffPlayPauseIsReplacedByAPauseOnlyTap() = tappedAfterACutOffJob(PLAY_PAUSE) {
        assertEquals(listOf("get_status", "app_pause"), received.toList())
    }

    @Test fun aCutOffDockIsReplaced() = tappedAfterACutOffJob("dock") {
        assertEquals(listOf("app_charge"), received.toList())
    }

    private fun tappedAfterACutOffJob(target: String, check: () -> Unit) = withWorkManager { manager ->
        vacuum(10, 1, 0)
        cutOff = true
        tapNow(target)
        until { jobs(manager, target).single().let { it.runAttemptCount == 1 && it.state == androidx.work.WorkInfo.State.ENQUEUED } }
        val old = jobs(manager, target).single().id
        received.clear()
        tapNow(target)
        until { jobs(manager, target).all { it.state.isFinished } && received.isNotEmpty() }
        assertTrue(jobs(manager, target).none { it.id == old && !it.state.isFinished })
        Thread.sleep(200)
        check()
    }

    @Test fun aFreshJobThatHasNotStartedIsNeverReplaced() = withWorkManager { manager ->
        for (target in listOf(PLAY_PAUSE, "dock")) {
            val fresh = androidx.work.OneTimeWorkRequestBuilder<SendWorker>()
                .setInitialDelay(1, java.util.concurrent.TimeUnit.HOURS).build()
            manager.enqueueUniqueWork(uniqueSendName(target), sendPolicy(), fresh).await()
            tapNow(target)
            assertEquals(androidx.work.WorkInfo.State.ENQUEUED, jobs(manager, target).single { it.id == fresh.id }.state)
        }
    }

    @Test fun aRunningDockIsNeverReplaced() = withWorkManager { manager ->
        held = "app_charge"
        tapNow("dock")
        until { "app_charge" in received }
        val first = jobs(manager, "dock").single().id
        tapNow("dock")
        assertEquals(first, jobs(manager, "dock").single().id)
        release.countDown()
        until { jobs(manager, "dock").all { it.state.isFinished } }
    }

    private suspend fun jobs(manager: androidx.work.WorkManager, target: String) =
        manager.getWorkInfosForUniqueWorkFlow(uniqueSendName(target)).first()

    private suspend fun tapNow(target: String) {
        advance(1)
        tapWidget(context, settings, target, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos(), -1) {}
    }

    private suspend fun until(done: suspend () -> Boolean) = kotlinx.coroutines.withTimeout(8_000) {
        while (!done()) kotlinx.coroutines.delay(10)
    }

    private fun withWorkManager(block: suspend kotlinx.coroutines.CoroutineScope.(androidx.work.WorkManager) -> Unit): Unit = runBlocking {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(
            context, androidx.work.Configuration.Builder().setWorkerFactory(factory).build(),
        )
        block(this, androidx.work.WorkManager.getInstance(context))
    }

    private fun sendInBackground(target: String, left: () -> Boolean): Thread {
        val job = request(target = target)
        val sending = kotlin.concurrent.thread { run(job) }
        val end = System.currentTimeMillis() + 5_000
        while (!left() && System.currentTimeMillis() < end) Thread.sleep(10)
        assertTrue(left())
        return sending
    }

    @Test fun aRoutineJustSentFromTheDockIsPausedAndLeftInDoubt() {
        startRoutine()
        vacuum(8, 0, 0)
        tap("Check vacuum", "get_status", "app_pause")
        tap("Check vacuum", "get_status", "app_pause") // it may still begin
        advance(10_000); tap("Nothing running", "get_status")
    }

    @Test fun aResumeJustSentNeverShowsNothingRunning() {
        vacuum(10, 1, 0); tap("Resumed", "get_status", "app_start")
        vacuum(8, 0, 0); tap("Paused", "get_status", "app_pause")
    }

    @Test fun aConfirmedPauseEndsTheStart() {
        vacuum(10, 1, 0); tap("Resumed", "get_status", "app_start")
        advance(1); tap("Paused", "get_status", "app_pause")
        advance(3_100); tap("Resumed", "get_status", "app_start")
    }

    @Test fun aConfirmedDockEndsTheStart() {
        startRoutine()
        dock()
        vacuum(8, 0, 0); tap("Nothing running", "get_status")
    }

    @Test fun aStartThatCannotBeWrittenIsStillRememberedAndSent() {
        use(breakTaps = true)
        vacuum(10, 1, 0); tap("Resumed", "get_status", "app_start")
        tap("Paused", "get_status", "app_pause")
        startRoutine()
    }

    @Test fun aTooLateResumeDoesNotCountAsAStart() {
        onStatus = { offset = 21_000 }
        vacuum(10, 1, 0); tap("Too late, tap again", "get_status")
        offset = 0; onStatus = {}
        tap("Resumed", "get_status", "app_start")
    }

    @Test fun aTapWhileAResumeAwaitsItsReplyWaitsAndOnlyPauses() {
        held = "app_start"
        whileSending("app_start")
        assertEquals(listOf("get_status", "app_start", "get_status", "app_pause"), received.toList())
        assertEquals("Paused", runBlocking { settings.tiles.first() }.getValue(PLAY_PAUSE).label)
    }

    @Test fun aTapThatCancelsAnUnsentResumeDoesNotResumeItself() {
        held = "get_status"
        whileSending("get_status")
        assertEquals(listOf("get_status", "get_status", "app_pause"), received.toList())
    }

    /** Taps a paused vacuum, taps twice more while [request] is unanswered, then lets it go. */
    private fun whileSending(request: String) = withWorkManager { manager ->
        suspend fun jobs() = jobs(manager, PLAY_PAUSE)
        suspend fun tapNow() = tapNow(PLAY_PAUSE)
        vacuum(10, 1, 0)
        received.clear()
        tapNow()
        until { request in received }
        assertEquals(1, jobs().size)
        tapNow()
        tapNow()
        assertEquals("one tap waits, the rest are ignored", 2, jobs().size)
        release.countDown()
        until { jobs().all { it.state.isFinished } && received.lastOrNull() == "app_pause" }
    }

    @Test fun aSendLeftOpenByADeadProcessCountsForThirtySeconds() = runBlocking {
        settings.leaving(LastSent.ROUTINE, 100, 4)
        // While this process has it open, it counts however long that takes.
        assertEquals(setOf(LastSent.ROUTINE), settings.justSent(100 + 60_000_000_000, 4))
        assertEquals(emptySet<LastSent>(), settings.justSent(101, 5))
        open()
        assertEquals(setOf(LastSent.ROUTINE), settings.justSent(100 + 29_900_000_000, 4))
        assertEquals(emptySet<LastSent>(), settings.justSent(100 + 30_000_000_000, 4))
        assertEquals(emptySet<LastSent>(), settings.justSent(101, 5))
    }

    @Test fun aRefusalLeavesWhatADeadProcessLeftOpen() = runBlocking {
        settings.leaving(LastSent.ROUTINE, 100, 4)
        open()
        settings.answered(settings.leaving(LastSent.ROUTINE, 200, 4), 300, refused = true)
        assertEquals(setOf(LastSent.ROUTINE), settings.justSent(9_000_000_000, 4))
        // And it does not turn into one this process has open.
        assertEquals(emptySet<LastSent>(), settings.justSent(40_000_000_000, 4))
    }

    @Test fun aRefusalLeavesTheEarlierOneInMemoryWhenNothingCanBeWritten() = runBlocking {
        use(breakTaps = true)
        settings.answered(settings.leaving(LastSent.ROUTINE, 100, 4), 200, refused = false)
        settings.answered(settings.leaving(LastSent.ROUTINE, 300, 4), 400, refused = true)
        assertEquals(setOf(LastSent.ROUTINE), settings.justSent(500, 4))
    }

    @Test fun anAnswerIsRememberedFromWhenItArrived() = runBlocking {
        val sent = settings.leaving(LastSent.DOCK, 100, 4)
        settings.answered(sent, 20_000_000_000, refused = false)
        open()
        assertEquals(setOf(LastSent.DOCK), settings.justSent(29_900_000_000, 4))
    }

    @Test fun aStopEndsOnlyWhatLeftBeforeItAndARoutineOnlyOnceAnswered() = runBlocking {
        val routine = settings.leaving(LastSent.ROUTINE, 100, 4)
        val resume = settings.leaving(LastSent.RESUME, 100, 4)
        settings.endStarts(99, 4)
        assertEquals(setOf(LastSent.ROUTINE, LastSent.RESUME), settings.justSent(101, 4))
        settings.endStarts(200, 4) // the routine's answer is still open
        assertEquals(setOf(LastSent.ROUTINE), settings.justSent(201, 4))
        settings.answered(resume, 300, refused = false) // ended already: stays ended
        assertEquals(setOf(LastSent.ROUTINE), settings.justSent(301, 4))
        settings.answered(routine, 300, refused = false)
        settings.endStarts(250, 4) // sent before the answer came
        assertEquals(setOf(LastSent.ROUTINE), settings.justSent(301, 4))
        settings.endStarts(400, 4)
        assertEquals(emptySet<LastSent>(), settings.justSent(401, 4))
    }

    @Test fun aTapMadeWhileAResumeIsBeingNotedStillCancelsIt() {
        var later: kotlinx.coroutines.Job? = null
        vacuum(10, 1, 0)
        onStatus = {
            // The next write is the resume noting that it is about to leave.
            duringTapWrite = {
                // Unconfined: runs as far as it can before the write carries on.
                later = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
                    recordWidgetTap(settings, "dock", android.os.SystemClock.elapsedRealtimeNanos() + 1, -1)
                }
            }
        }
        tap("Not sent", "get_status")
        runBlocking { later!!.join() }
        // Refused, so nothing counts as just sent.
        onStatus = {}
        advance(1)
        tap("Resumed", "get_status", "app_start")
    }

    @Test fun aFailedJobLookupStillRecordsTheTapAndQueuesAPause() = withWorkManager { manager ->
        vacuum(10, 1, 0)
        val before = android.os.SystemClock.elapsedRealtimeNanos()
        advance(1)
        tapWidget(
            context, settings, PLAY_PAUSE, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos(), -1,
            lookUp = { _, _ -> throw java.io.IOException() },
        ) {}
        assertFalse(settings.resumeGuard(before, -1).publish { error("the tap was not recorded") })
        until { received.lastOrNull() == "app_pause" }
        assertEquals(listOf("get_status", "app_pause"), received.toList())
        until { jobs(manager, PLAY_PAUSE).all { it.state.isFinished } }
    }

    @Test fun aTapStillLookingForJobsStopsWhatIsAboutToLeave() = withWorkManager { manager ->
        vacuum(10, 1, 0)
        for ((target, routine) in listOf("dock" to false, PLAY_PAUSE to false, "dock" to true)) {
            val sent = android.os.SystemClock.elapsedRealtimeNanos()
            val look = kotlinx.coroutines.CompletableDeferred<Unit>()
            var tapping: kotlinx.coroutines.Job? = null
            val tapped: suspend () -> Unit = {
                advance(1)
                tapping = slowTap(target, look)
            }
            val guard = if (routine) settings.routineGuard(sent, -1, tapped) else settings.resumeGuard(sent, -1, tapped)
            assertFalse("$target, routine $routine", guard.publish { error("must not send") })
            look.complete(Unit)
            tapping!!.join()
            until { jobs(manager, target).all { it.state.isFinished } }
        }
    }

    @Test fun aTapWaitingItsTurnStopsAResumeThatIsAboutToLeave() = withWorkManager { manager ->
        vacuum(10, 1, 0)
        val look = kotlinx.coroutines.CompletableDeferred<Unit>()
        val ahead = slowTap("dock", look) // older than the resume, and holding the queue
        advance(1)
        val sent = android.os.SystemClock.elapsedRealtimeNanos()
        var waiting: kotlinx.coroutines.Job? = null
        val guard = settings.resumeGuard(sent, -1) {
            advance(1)
            waiting = slowTap(PLAY_PAUSE, look)
        }
        assertFalse(guard.publish { error("must not send") })
        look.complete(Unit)
        ahead.join()
        waiting!!.join()
        until { (jobs(manager, "dock") + jobs(manager, PLAY_PAUSE)).all { it.state.isFinished } }
    }

    @Test fun aTapThatCancelledAResumeAlreadyOverOnlyPauses() = withWorkManager { manager ->
        vacuum(10, 1, 0)
        held = "get_status"
        tapNow(PLAY_PAUSE)
        until { "get_status" in received }
        val first = jobs(manager, PLAY_PAUSE).single().id
        val look = kotlinx.coroutines.CompletableDeferred<Unit>()
        advance(1)
        val tapping = slowTap(PLAY_PAUSE, look)
        release.countDown()
        until { manager.getWorkInfoByIdFlow(first).first()!!.state.isFinished }
        assertEquals(listOf("get_status"), received.toList())
        look.complete(Unit)
        tapping.join()
        until { received.size == 3 && jobs(manager, PLAY_PAUSE).all { it.state.isFinished } }
        assertEquals(listOf("get_status", "get_status", "app_pause"), received.toList())
    }

    /** A tap whose look at the queued jobs does not return until [look] does. */
    private fun kotlinx.coroutines.CoroutineScope.slowTap(
        target: String, look: kotlinx.coroutines.CompletableDeferred<Unit>,
    ) = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
        tapWidget(
            context, settings, target, System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos(), -1,
            lookUp = { manager, name ->
                look.await()
                manager.getWorkInfosForUniqueWorkFlow(name).first()
            },
        ) {}
    }

    @Test fun aRerunJobNeverResumesButMayPause() {
        vacuum(10, 1, 0); tap("Failed", "get_status", attempt = 1)
        vacuum(5, 1, 0); tap("Paused", "get_status", "app_pause", attempt = 1)
    }

    @Test fun aLaterDockTapCancelsAResumeButNeverAPause() {
        for (target in listOf("dock", PLAY_PAUSE)) {
            use() // a fresh store, so the last round's Pause does not count as a double tap
            onStatus = { laterTap(target) }
            vacuum(10, 1, 0); tap("Not sent", "get_status")
            vacuum(5, 1, 0); tap("Paused", "get_status", "app_pause")
        }
    }

    @Test fun aResumeLaterThanTwentySecondsIsNotSentAndNeitherIsAPause() {
        onStatus = { offset = 21_000 }
        vacuum(10, 1, 0); tap("Too late, tap again", "get_status")
        offset = 0
        vacuum(5, 1, 0); tap("Too late, tap again", "get_status")
    }

    @Test fun anUnrecordedTapMayPauseButNotResume() {
        vacuum(10, 1, 0); tap("Failed", "get_status", request = request(recorded = false))
        vacuum(5, 1, 0); tap("Paused", "get_status", "app_pause", request = request(recorded = false))
    }

    @Test fun withoutAnAttemptMarkerItMayPauseButNotResume() {
        use(breakAttempts = true)
        vacuum(10, 1, 0); tap("Failed", "get_status")
        vacuum(5, 1, 0); tap("Paused", "get_status", "app_pause")
    }

    @Test fun aJobFromBeforeARebootSendsNothing() {
        android.provider.Settings.Global.putInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 7)
        vacuum(5, 1, 0)
        tap("Too late, tap again", request = request(boot = 6))
        tap("Paused", "get_status", "app_pause", request = request(boot = 7))
    }

    @Test fun theTwentySecondsAreAlsoCountedByTheClockThatCannotBeChanged() {
        android.provider.Settings.Global.putInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, 7)
        vacuum(5, 1, 0)
        // The wall clock says the tap is new; the time since boot says it is 21 seconds old.
        val old = android.os.SystemClock.elapsedRealtimeNanos() - 21_000_000_000L
        tap("Too late, tap again", "get_status", request = requestForTap(PLAY_PAUSE, System.currentTimeMillis(), old, boot = 7))
    }

    @Test fun aPauseIsReadBackAfterProcessDeathButNotAfterAReboot() = runBlocking {
        settings.recordPause(100, 1)
        assertFalse(settings.pausedJustBefore(101, 2))
        open()
        assertTrue(settings.pausedJustBefore(101, 1))
        assertFalse(settings.pausedJustBefore(101, 2))
    }

    @Test fun aLaterTapIsReadBackAfterProcessDeath() = runBlocking {
        recordWidgetTap(settings, "dock", 101, 4)
        open()
        assertFalse(settings.resumeGuard(100, 4).publish { error("must not send") })
        assertFalse(settings.routineGuard(100, 4).publish { error("must not send") })
    }

    @Test fun aRestartedJobSendsNothing() {
        vacuum(5, 1, 0)
        val job = request()
        tap("Paused", "get_status", "app_pause", request = job)
        vacuum(10, 1, 0)
        tap("Check vacuum", request = job)
    }

    private fun serve(socket: java.net.Socket) {
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        check(input.packet().first == 0x10)
        output.packet(0x20, byteArrayOf(0, 0, 0))
        val subscription = DataInputStream(input.packet().second.inputStream())
        val packetId = subscription.readUnsignedShort()
        output.packet(0x90, byteArrayOf((packetId shr 8).toByte(), packetId.toByte(), 0, 0))
        while (true) {
            val (type, body) = input.packet()
            if (type != 0x30) return
            val published = DataInputStream(body.inputStream())
            published.readUTF()
            published.readUnsignedByte()
            val frame = MqttFrames.parseFrame(session.localKey, published.readBytes())
            val outer = Json.parseToJsonElement(frame.payload.decodeToString()).jsonObject
            val rpc = Json.parseToJsonElement(outer.getValue("dps").jsonObject.getValue("101").jsonPrimitive.content).jsonObject
            val method = rpc.getValue("method").jsonPrimitive.content
            val id = rpc.getValue("id").jsonPrimitive.int
            received += method
            if (method == held) {
                held = null
                release.await()
            }
            val result = if (method == "get_status") {
                onStatus()
                status ?: continue
            } else if (method == refused) "\"unknown_method\"" else "\"ok\""
            val reply = buildJsonObject {
                put("dps", buildJsonObject { put("102", """{"id":$id,"result":$result}""") })
            }
            val bytes = MqttFrames.buildFrame(session.localKey, 123456, 12345, 1700000000, 102, reply.toString().toByteArray())
            val response = java.io.ByteArrayOutputStream()
            DataOutputStream(response).apply {
                writeUTF("rr/m/o/testUser/2657fcd1/fixture")
                writeByte(0)
                write(bytes)
            }
            output.packet(0x30, response.toByteArray())
        }
    }
}
