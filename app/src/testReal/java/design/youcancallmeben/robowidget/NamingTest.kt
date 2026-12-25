package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.*
import org.junit.Assert.*
import org.junit.Test

class NamingTest {
    private val real = listOf("a" to "VM corridor ", "b" to "VM ⬆️ upstairs", "c" to "VM 🚽 ", "d" to "VM 🧑🏻‍🍳      ")
    private val names = listOf("Corridor", "Upstairs", "Bathroom", "Kitchen")

    private fun shown(list: List<RoutineEntry>) =
        list.map { Labels.displayName(it, list) }

    private val saved = mergeRoutines(emptyList(), real)

    @Test fun addingARoutineWithoutThePrefixKeepsEveryName() {
        val after = mergeRoutines(saved, real + ("e" to "Quick clean"))
        assertEquals(names + "Quick clean", shown(after))
    }

    @Test fun renamingARoutineKeepsTheOthers() {
        val after = mergeRoutines(saved, listOf("a" to "Quick clean") + real.drop(1))
        assertEquals(listOf("Quick clean") + names.drop(1), shown(after))
    }

    @Test fun deletingDownToOneRoutineKeepsItsName() {
        for ((index, routine) in real.withIndex()) {
            assertEquals(listOf(names[index]), shown(mergeRoutines(saved, listOf(routine))))
            assertEquals(listOf(names[index]), shown(mergeRoutines(emptyList(), listOf(routine))))
        }
    }

    @Test fun editedNamesAreNeverRecomputed() {
        val edited = saved.map { it.copy(label = "Mine ${it.id}", labelEdited = true) }
        val after = mergeRoutines(edited, listOf("a" to "Quick clean", "c" to "VM 🚽"))
        assertEquals(listOf("Mine a", "Mine c"), shown(after))
    }

    @Test fun defaultNamesThatCollideFallBackToTheRoborockName() {
        val list = mergeRoutines(emptyList(), listOf("a" to "VM corridor", "b" to "Corridor", "c" to "VM 🚽"))
        assertEquals(listOf("VM corridor", "Corridor", "Bathroom"), shown(list))
        // Hiding one of the two ends the collision.
        assertEquals("Corridor", shown(list.map { if (it.id == "b") it.copy(visible = false) else it })[0])
        val taken = list.map { if (it.id == "b") it.copy(label = "Bathroom", labelEdited = true) else it }
        assertEquals(listOf("Corridor", "Bathroom", "VM 🚽"), shown(taken))
    }

    @Test fun settingsFromTheInstalledBuildShowTheRightNames() {
        val tonedChef = "🧑🏻‍🍳"
        val installed = listOf(
            RoutineEntry("a", "VM corridor ", "Corridor", "🧹", order = 0, labelEdited = false),
            RoutineEntry("c", "VM 🚽 ", "VM", "🚽", order = 1, labelEdited = false),
            RoutineEntry("d", "VM $tonedChef", tonedChef, "🧑", order = 2, labelEdited = false),
        )
        assertEquals(listOf("Corridor", "Bathroom", "Kitchen"), shown(installed))
    }

    /** An older build named a lone ⬆️ itself. Updating must not take that name away. */
    @Test fun aSavedNameThatNoRuleGivesAnyMoreIsKept() {
        val installed = RoutineEntry("b", "VM ⬆️", "Landing", "⬆️", labelEdited = false)
        assertEquals(listOf("Landing"), shown(listOf(installed)))
        assertEquals(listOf("Landing"), shown(mergeRoutines(listOf(installed), listOf("b" to "VM ⬆️"))))
        assertEquals(listOf("⬆️"), shown(mergeRoutines(emptyList(), listOf("b" to "VM ⬆️"))))
        // Kept or not, it was never typed by the user, so it gives way to a routine really called that.
        val both = mergeRoutines(listOf(installed), listOf("b" to "VM ⬆️", "x" to "Landing"))
        assertEquals(listOf("VM ⬆️", "Landing"), shown(both))
        // Renamed in Roborock, it may clean somewhere else now: the old name would mislead.
        assertEquals(listOf("Downstairs"), shown(mergeRoutines(listOf(installed), listOf("b" to "VM ⬆️ downstairs"))))
    }

    @Test fun theFourRoutinesGetTheirEmojiAsWritten() {
        assertEquals(listOf("🚪", "⬆️", "🚽", "🧑🏻‍🍳"), saved.map(Labels::emoji))
    }

    @Test fun emojiIsFilledInForStoredSettingsAndAnEditedOneIsKept() {
        val stored = RoutineEntry("d", "VM 🧑🏻‍🍳", "Kitchen🧑🏻‍🍳", "🧑", labelEdited = true)
        assertEquals("🧑🏻‍🍳", Labels.emoji(stored))
        val refreshed = mergeRoutines(listOf(stored), listOf("d" to stored.originalName)).single()
        assertEquals("Kitchen🧑🏻‍🍳" to "🧑🏻‍🍳", refreshed.label to refreshed.icon)
        val chosen = stored.copy(icon = "🍝", iconEdited = true)
        assertEquals("🍝", mergeRoutines(listOf(chosen), listOf("d" to "VM 🍳")).single().icon)
    }
}
