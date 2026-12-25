package design.youcancallmeben.robowidget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import design.youcancallmeben.robowidget.core.RoutineEntry
import design.youcancallmeben.robowidget.core.LastSent
import design.youcancallmeben.robowidget.core.SettingsStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

// A damaged file is replaced with an empty one, or it would block every send for good.
// What losing a journal can still do, all inside the 20 s after a tap and without a reboot:
// if the process dies and the file is then found damaged, a restarted routine or resume whose
// command had already gone out can be sent a second time (lost attempt marker), and one still
// waiting can go out although Play/Pause or Dock was tapped after it (lost tap record).
private const val DOUBLE_TAP_NANOS = 3_000_000_000L
private const val JUST_SENT_NANOS = 10_000_000_000L
private const val LEFT_OPEN_NANOS = 30_000_000_000L
private val replaceDamaged = ReplaceFileCorruptionHandler { emptyPreferences() }
private val Context.dataStore by preferencesDataStore(name = "settings", corruptionHandler = replaceDamaged)
private val Context.attemptStore by preferencesDataStore(name = "send_attempts", corruptionHandler = replaceDamaged)
private val Context.tapStore by preferencesDataStore(name = "send_taps", corruptionHandler = replaceDamaged)

/**
 * DataStore-backed settings: routines (id, original name, label, icon,
 * visible, order), rate-limit timestamps, last action.
 */
class DataStoreSettings(
    context: Context,
    private val store: DataStore<Preferences> = context.dataStore,
    private val attempts: DataStore<Preferences> = context.attemptStore,
    private val taps: DataStore<Preferences> = context.tapStore,
) : SettingsStore, design.youcancallmeben.robowidget.core.AttemptMarkers {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val ROUTINES = stringPreferencesKey("routines_json")
        val LAST_ACTION = stringPreferencesKey("last_action")
        val REFRESH_NOTICE = stringPreferencesKey("refresh_notice")
        fun rateKey(bucket: String) = stringPreferencesKey("rate_$bucket")
    }

    override val routines: Flow<List<RoutineEntry>> = store.data.map { prefs ->
        parseRoutines(prefs[Keys.ROUTINES])
    }

    override val lastAction: Flow<String?> = store.data.map { it[Keys.LAST_ACTION] }

    val refreshNotice: Flow<String?> = store.data.map { it[Keys.REFRESH_NOTICE] }

    suspend fun setRefreshNotice(message: String?) {
        store.edit { prefs ->
            if (message == null) prefs.remove(Keys.REFRESH_NOTICE) else prefs[Keys.REFRESH_NOTICE] = message
        }
    }

    override val rateEvents: Flow<Map<String, List<Long>>> = store.data.map { prefs ->
        prefs.asMap().filterKeys { it.name.startsWith("rate_") }
            .mapKeys { it.key.name.removePrefix("rate_") }
            .mapValues { parseLongList(it.value as? String) }
    }

    private fun parseRoutines(raw: String?): List<RoutineEntry> {
        if (raw.isNullOrEmpty()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(RoutineEntry.serializer()), raw).sortedBy { it.order }
        }.getOrDefault(emptyList())
    }

    private fun parseLongList(raw: String?): List<Long> =
        raw?.split(",")?.mapNotNull { it.toLongOrNull() } ?: emptyList()

    override suspend fun currentRoutines(): List<RoutineEntry> = routines.first()

    override suspend fun replaceRoutines(routines: List<RoutineEntry>) {
        store.edit {
            it[Keys.ROUTINES] = json.encodeToString(
                ListSerializer(RoutineEntry.serializer()),
                routines.sortedBy { r -> r.order },
            )
        }
    }

    override suspend fun setRoutine(routine: RoutineEntry) {
        val current = currentRoutines().associateBy { it.id }.toMutableMap()
        current[routine.id] = routine
        replaceRoutines(current.values.toList())
    }

    override suspend fun setLastAction(text: String) {
        store.edit {
            it[Keys.LAST_ACTION] = text
        }
    }

    override suspend fun rateEventsNow(): Map<String, List<Long>> = rateEvents.first()

    override suspend fun replaceRateEvents(bucket: String, events: List<Long>) {
        store.edit { it[Keys.rateKey(bucket)] = events.joinToString(",") }
    }

    private fun attemptKey(workId: String) = longPreferencesKey("attempt_at_$workId")
    private fun tileKey(target: String) = stringPreferencesKey("tile_$target")
    private fun acceptedKey(target: String) = longPreferencesKey("accepted_$target")
    private val latestInterruption = longPreferencesKey("latest_interruption")
    private val latestPauseOrDock = longPreferencesKey("latest_pause_or_dock")
    private val interruptionBoot = androidx.datastore.preferences.core.intPreferencesKey("interruption_boot")
    private val tapLock = Mutex()
    private val pausedAt = longPreferencesKey("paused_at")
    private val pausedBoot = androidx.datastore.preferences.core.intPreferencesKey("paused_boot")

    /** The latest taps of this boot. Kept apart from [tapLock], which a send holds while it leaves. */
    private data class Taps(val boot: Int, val latest: Long, val pauseOrDock: Long)
    private val memoryTaps = java.util.concurrent.atomic.AtomicReference<Taps?>()
    /** The taps made by the time a resume was last cancelled by one of them. */
    @Volatile private var cancelling: Taps? = null

    /** Makes a tap visible to whatever is about to leave. Waits for nothing. */
    internal fun noteTap(target: String, tap: Long, boot: Int) {
        val pauseOrDock = target == PLAY_PAUSE || target == "dock"
        memoryTaps.updateAndGet { old ->
            val before = old?.takeIf { it.boot == boot } ?: Taps(boot, Long.MIN_VALUE, Long.MIN_VALUE)
            Taps(boot, maxOf(tap, before.latest), if (pauseOrDock) maxOf(tap, before.pauseOrDock) else before.pauseOrDock)
        }
    }

    /** Whether the tap at [tap] may be one that cancelled a resume, and so must not resume itself. */
    internal fun cancelledAResume(tap: Long, boot: Int): Boolean =
        cancelling?.let { it.boot == boot && tap <= it.latest } == true
    private var memoryPaused: Pair<Int, Long>? = null
    /** The last thing sent of one kind. Times are since boot; [answeredAt] is null while it is open. */
    internal data class Sent(val boot: Int, val leftAt: Long, val answeredAt: Long? = null)

    /** A send on its way, and what it replaced, in case it turns out not to count. */
    internal class Sending(val kind: LastSent, val sent: Sent, val before: Sent?, var stored: String? = null)

    private val memorySent = java.util.concurrent.ConcurrentHashMap<LastSent, Sent>()
    private fun sentKey(kind: LastSent) = stringPreferencesKey("sent_${kind.name}")
    private fun Sent.encoded() = listOfNotNull(boot, leftAt, answeredAt).joinToString(",")
    private fun decodeSent(value: String?): Sent? = value?.split(",")?.let { parts ->
        Sent(parts[0].toInt(), parts[1].toLong(), parts.getOrNull(2)?.toLong())
    }

    /** Called just before a command leaves. Failing to write it must not hold the command back. */
    internal suspend fun leaving(kind: LastSent, at: Long, boot: Int): Sending {
        val sending = Sending(kind, Sent(boot, at), memorySent[kind])
        memorySent[kind] = sending.sent
        bestEffort {
            taps.edit {
                sending.stored = it[sentKey(kind)]
                it[sentKey(kind)] = sending.sent.encoded()
            }
        }
        return sending
    }

    /** The answer or timeout arrived at [at]. A [refused] command never happened. */
    internal suspend fun answered(sending: Sending, at: Long, refused: Boolean) {
        val now = if (refused) sending.before else sending.sent.copy(answeredAt = at)
        // Ended or overtaken meanwhile: leave what is there.
        if (memorySent[sending.kind] != sending.sent) return
        if (now == null) memorySent.remove(sending.kind) else memorySent[sending.kind] = now
        // The disk may hold what a dead process left, which memory never had.
        val stored = if (refused) sending.stored else now?.encoded()
        bestEffort {
            taps.edit { if (stored == null) it.remove(sentKey(sending.kind)) else it[sentKey(sending.kind)] = stored }
        }
    }

    /**
     * What a tap at [tap] cannot trust the vacuum's status about: whatever is still open, or was
     * answered within ten seconds. After the process died, thirty seconds from when it left.
     */
    internal suspend fun justSent(tap: Long, boot: Int): Set<LastSent> {
        val stored = try {
            taps.data.first()
        } catch (_: java.io.IOException) {
            null
        }
        fun Sent.recent() = this.boot == boot && tap - (answeredAt ?: leftAt) < JUST_SENT_NANOS
        return LastSent.entries.filterTo(mutableSetOf()) { kind ->
            val here = memorySent[kind]
            val disk = decodeSent(stored?.get(sentKey(kind)))
            here != null && here.boot == boot && (here.answeredAt == null || here.recent()) ||
                disk != null && if (disk.answeredAt != null) disk.recent()
                else disk.boot == boot && tap - disk.leftAt < LEFT_OPEN_NANOS
        }
    }

    /**
     * A counted Pause or a confirmed Dock, sent at [stoppedAt], ends the starts that left before
     * it. A routine whose answer was still open then may yet begin, so it stays.
     */
    internal suspend fun endStarts(stoppedAt: Long, boot: Int) {
        fun Sent.ended(kind: LastSent) = this.boot == boot && leftAt < stoppedAt &&
            (kind == LastSent.RESUME || answeredAt != null && answeredAt < stoppedAt)
        for (kind in listOf(LastSent.ROUTINE, LastSent.RESUME)) {
            if (memorySent[kind]?.ended(kind) == true) memorySent.remove(kind)
            bestEffort { taps.edit { if (decodeSent(it[sentKey(kind)])?.ended(kind) == true) it.remove(sentKey(kind)) } }
        }
    }

    override suspend fun has(workId: String): Boolean = attempts.data.first()[attemptKey(workId)] != null

    override suspend fun put(workId: String) {
        val now = System.currentTimeMillis()
        attempts.edit { prefs ->
            for ((key, value) in prefs.asMap()) {
                if (key.name.startsWith("attempt_at_") && value is Long && now - value > 86_400_000L) {
                    prefs.remove(key)
                }
            }
            prefs[attemptKey(workId)] = now
        }
    }

    /** Remembers a tap before it is queued, so it can cancel what is still waiting to be sent. */
    internal suspend fun recordTap(target: String, tap: Long, boot: Int) {
        val pauseOrDock = target == PLAY_PAUSE || target == "dock"
        noteTap(target, tap, boot)
        writeTap(pauseOrDock, tap, boot)
    }

    private suspend fun writeTap(pauseOrDock: Boolean, tap: Long, boot: Int): Unit = tapLock.withLock {
        taps.edit { prefs ->
            if (prefs[interruptionBoot] != boot) {
                prefs.remove(latestInterruption)
                prefs.remove(latestPauseOrDock)
            }
            prefs[latestInterruption] = maxOf(tap, prefs[latestInterruption] ?: Long.MIN_VALUE)
            if (pauseOrDock) prefs[latestPauseOrDock] = maxOf(tap, prefs[latestPauseOrDock] ?: Long.MIN_VALUE)
            prefs[interruptionBoot] = boot
        }
        Unit
    }

    /** [at] is time since boot, so a clock change cannot shorten or stretch the double-tap rule. */
    internal suspend fun recordPause(at: Long, boot: Int) {
        memoryPaused = boot to at
        taps.edit {
            it[pausedAt] = at
            it[pausedBoot] = boot
        }
    }

    /** Whether a tap at [tap] comes too soon after a confirmed Pause to resume. */
    internal suspend fun pausedJustBefore(tap: Long, boot: Int): Boolean {
        val stored = try {
            taps.data.first().let { prefs -> prefs[pausedBoot]?.let { it to (prefs[pausedAt] ?: return@let null) } }
        } catch (_: java.io.IOException) {
            null
        }
        return listOfNotNull(memoryPaused, stored).any { (pausedOn, at) ->
            pausedOn == boot && tap - at < DOUBLE_TAP_NANOS
        }
    }

    /** [beforeSend] runs only once no later tap forbids sending, and just before it. */
    internal fun resumeGuard(tap: Long, boot: Int, beforeSend: suspend () -> Unit = {}) =
        interruptionGuard(tap, boot, pauseOrDockOnly = false, beforeSend)

    internal fun routineGuard(tap: Long, boot: Int, beforeSend: suspend () -> Unit = {}) =
        interruptionGuard(tap, boot, pauseOrDockOnly = true, beforeSend)

    private fun interruptionGuard(tap: Long, boot: Int, pauseOrDockOnly: Boolean, beforeSend: suspend () -> Unit) =
        design.youcancallmeben.robowidget.core.PublishGuard { publish ->
            tapLock.withLock {
                val prefs = try {
                    taps.data.first()
                } catch (_: java.io.IOException) {
                    throw design.youcancallmeben.robowidget.core.SendRefused(design.youcancallmeben.robowidget.core.UserMessages.FAILED)
                }
                val marker = if (pauseOrDockOnly) latestPauseOrDock else latestInterruption
                fun laterInMemory() = memoryTaps.get()?.let {
                    it.boot == boot && (if (pauseOrDockOnly) it.pauseOrDock else it.latest) > tap
                } == true
                val laterTap = laterInMemory() ||
                    (prefs[interruptionBoot] == boot && (prefs[marker] ?: Long.MIN_VALUE) > tap)
                fun cancel(): Boolean {
                    if (!pauseOrDockOnly) cancelling = memoryTaps.get()
                    return false
                }
                if (laterTap) cancel()
                else {
                    beforeSend()
                    // Again: a tap may have arrived while that was writing.
                    if (laterInMemory()) cancel()
                    else {
                        publish()
                        true
                    }
                }
            }
        }

    /** Evaluate and update against the latest snapshot inside the same transaction. */
    internal suspend fun expireTiles(now: Long): Boolean {
        var staleSend = false
        store.edit { prefs ->
            for ((key, value) in prefs.asMap()) {
                if (!key.name.startsWith("tile_") || value !is String) continue
                val tile = runCatching { json.decodeFromString<WidgetState>(value) }.getOrNull() ?: continue
                when (tile.snapshot.effective(now)) {
                    design.youcancallmeben.robowidget.core.ButtonSnapshot.TileState.IDLE -> {
                        prefs.remove(key)
                    }
                    design.youcancallmeben.robowidget.core.ButtonSnapshot.TileState.FAILED -> {
                        if (tile.snapshot.state == design.youcancallmeben.robowidget.core.ButtonSnapshot.TileState.SENDING) {
                            prefs[tileKey(key.name.removePrefix("tile_"))] = json.encodeToString(
                                WidgetState.result(design.youcancallmeben.robowidget.core.Outcome.Unconfirmed, now),
                            )
                            staleSend = true
                            }
                    }
                    else -> Unit
                }
            }
        }
        return staleSend
    }

    internal val tiles: Flow<Map<String, WidgetState>> = store.data.map { prefs ->
        prefs.asMap().entries.filter { it.key.name.startsWith("tile_") }.mapNotNull { (key, value) ->
            runCatching { key.name.removePrefix("tile_") to json.decodeFromString<WidgetState>(value as String) }.getOrNull()
        }.toMap()
    }

    internal suspend fun updateTile(target: String, tile: WidgetState, accepted: Boolean = false) {
        store.edit {
            it[tileKey(target)] = json.encodeToString(tile)
            if (accepted) it[acceptedKey(target)] = tile.snapshot.since
        }
    }

    internal suspend fun lastAcceptedAt(target: String) = store.data.first()[acceptedKey(target)]

    internal suspend fun clearAccountSettings() {
        store.edit { prefs ->
            prefs.remove(Keys.ROUTINES)
            prefs.remove(Keys.LAST_ACTION)
            prefs.remove(Keys.REFRESH_NOTICE)
            prefs.asMap().keys.filter { it.name.startsWith("tile_") || it.name.startsWith("accepted_") }
                .forEach { prefs.remove(it) }
        }
    }
}
