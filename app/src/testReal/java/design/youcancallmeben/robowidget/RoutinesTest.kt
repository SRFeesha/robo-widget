package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.*
import design.youcancallmeben.robowidget.core.ButtonSnapshot.TileState.*
import org.junit.Assert.*
import org.junit.Test

class RoutinesTest {
    private val originals = listOf("VM corridor ", "VM ⬆️ upstairs", "VM 🚽 ", "VM 🧑‍🍳      ")

    @Test fun labelsPreserveWholeEmojiAndTrimSharedPrefix() {
        assertEquals(listOf(
            Labels.Parsed("🚪", "Corridor"), Labels.Parsed("⬆️", "Upstairs"),
            Labels.Parsed("🚽", "Bathroom"), Labels.Parsed("🧑‍🍳", "Kitchen"),
        ), originals.map(Labels::parse))
    }

    @Test fun refreshPreservesUserOrderAndPreferences() {
        val old = listOf(
            RoutineEntry("a", "VM corridor", "Hall", "🚪", false, 1, iconEdited = true),
            RoutineEntry("b", "VM 🚽", "Bath", "🛁", true, 0),
            RoutineEntry("c", "VM ⬆️", "", "⬆️", true, 2),
        )
        val merged = mergeRoutines(old, listOf("a" to "VM hall", "d" to "VM 🧑‍🍳", "b" to "VM 🚽"))
        assertEquals(listOf("b", "a", "d"), merged.map { it.id })
        assertEquals(old[0].copy(originalName = "VM hall"), merged[1])
        assertEquals(RoutineEntry("d", "VM 🧑‍🍳", "Kitchen", "🧑‍🍳", true, 2, labelEdited = false), merged[2])
    }

    @Test fun labelsRemoveInlineEmojiAndKeepAnUnknownEmojiOnlyName() {
        assertEquals("Upstairs landing", Labels.parse("VM upstairs 🪴 landing").label)
        assertEquals("🪴", Labels.parse("VM 🪴").label)
    }

    @Test fun legacyDefaultsUpgradeWithoutOverwritingCustomNames() {
        val old = listOf(
            RoutineEntry("a", "VM corridor ", "corridor", "🧹", order = 0),
            RoutineEntry("b", "VM ⬆️ upstairs", "", "⬆️", order = 1),
            RoutineEntry("c", "VM 🚽 ", "Guest", "🚽", order = 2),
            RoutineEntry("d", "VM 🧑‍🍳      ", "Kitchen after dinner", "🧑‍🍳", order = 3, labelEdited = true),
        )
        val refreshed = mergeRoutines(old, originals.mapIndexed { index, name -> old[index].id to name })
        assertEquals(listOf("Corridor", "Upstairs", "Guest", "Kitchen after dinner"), refreshed.map { it.label })
    }

    @Test fun emojiDefaultsIgnoreEverySkinToneAndVariationSelector() {
        for (skin in 0x1F3FB..0x1F3FF) {
            val tone = String(Character.toChars(skin))
            for (cook in listOf("🧑", "👨", "👩")) {
                assertEquals("Kitchen", Labels.parse("VM $cook${tone}‍🍳️").label)
            }
            assertEquals("Bathroom", Labels.parse("VM 🚽️$tone").label)
        }
    }

    @Test fun refreshRepairsKnownAndLegacyChefDefaultsButPreservesEdits() {
        val cook = "👩🏻‍🍳"
        val entries = listOf(
            RoutineEntry("a", "VM $cook", cook, cook, order = 0, labelEdited = false),
            RoutineEntry("b", "VM $cook", cook, cook, order = 1),
            RoutineEntry("c", "VM $cook", cook, cook, order = 2, labelEdited = true),
            RoutineEntry("d", "VM $cook", "After dinner", cook, order = 3),
        )
        assertEquals(listOf("Kitchen", "Kitchen", cook, "After dinner"),
            mergeRoutines(entries, entries.map { it.id to it.originalName }).map { it.label })
    }

    @Test fun buttonSnapshotsExpire() {
        assertEquals(SUCCEEDED, ButtonSnapshot(SUCCEEDED, 1).effective(4_000))
        assertEquals(IDLE, ButtonSnapshot(SUCCEEDED, 1).effective(4_002))
        assertEquals(SENDING, ButtonSnapshot(SENDING, 1).effective(30_000))
        assertEquals(FAILED, ButtonSnapshot(SENDING, 1).effective(30_002))
        assertEquals(FAILED, ButtonSnapshot(FAILED, 1).effective(60_000))
        assertEquals(IDLE, ButtonSnapshot(FAILED, 1).effective(60_002))
    }
}
