package design.youcancallmeben.robowidget.core

import kotlinx.coroutines.flow.Flow

/**
 * Persistent app settings. The DataStore implementation lives in the app
 * layer; unit tests use an in-memory fake.
 */
interface SettingsStore {
    val routines: Flow<List<RoutineEntry>>
    val lastAction: Flow<String?>
    val rateEvents: Flow<Map<String, List<Long>>>

    suspend fun currentRoutines(): List<RoutineEntry>
    suspend fun replaceRoutines(routines: List<RoutineEntry>)
    suspend fun setRoutine(routine: RoutineEntry)
    suspend fun setLastAction(text: String)
    suspend fun rateEventsNow(): Map<String, List<Long>>
    suspend fun replaceRateEvents(bucket: String, events: List<Long>)
}

/**
 * Merge a fresh routine list into the stored one, per spec.md "Data":
 * keep the user's name, emoji, order and visibility by routine id, append new
 * routines as visible at the end, drop the missing ones.
 */
fun mergeRoutines(old: List<RoutineEntry>, fresh: List<Pair<String, String>>): List<RoutineEntry> {
    val names = fresh.toMap()
    val retained = old.sortedBy { it.order }.filter { it.id in names }
    val retainedIds = retained.map { it.id }.toSet()
    val added = fresh.filterNot { it.first in retainedIds }.map { (id, name) ->
        val parsed = Labels.parse(name)
        RoutineEntry(id, name, parsed.label, parsed.icon, labelEdited = false)
    }
    return (retained.map {
        val originalName = names.getValue(it.id)
        val parsed = Labels.parse(originalName)
        // Decided against the old Roborock name, which is what the saved one was computed from.
        // One that no rule gives any more stays only while that Roborock name does.
        val computed = Labels.usesDefault(it) || (it.labelEdited == false && originalName != it.originalName)
        it.copy(
            originalName = originalName,
            label = if (computed) parsed.label else it.label,
            labelEdited = if (computed) false else it.labelEdited,
            icon = if (it.iconEdited == true) it.icon else parsed.icon,
        )
    } + added)
        .mapIndexed { index, routine -> routine.copy(order = index) }
}
