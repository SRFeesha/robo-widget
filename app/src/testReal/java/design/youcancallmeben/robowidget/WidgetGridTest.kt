package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.Labels
import design.youcancallmeben.robowidget.core.RoutineEntry
import org.junit.Assert.*
import org.junit.Test

class WidgetGridTest {
    private fun names(grid: WidgetGrid) = grid.keys.map { it.action }
    private val controls = listOf(KeyAction.Roborock, KeyAction.PlayPause, KeyAction.Dock)
    private fun routines(count: Int) = List(count) { KeyAction.Routine(it) }

    @Test fun theRealWidthPicksTheLayout() {
        assertEquals(CardSize.NARROW, WidgetGrid(199f, 281f, 4, false).size)
        assertEquals(CardSize.DEFAULT, WidgetGrid(200f, 281f, 4, false).size)
        assertEquals(CardSize.DEFAULT, WidgetGrid(226f, 281f, 4, false).size)
        assertEquals(CardSize.WIDE, WidgetGrid(301f, 421f, 4, false).size)
    }

    @Test fun theCardStaysLandscapeScaledDownAndCentred() {
        val phone = WidgetGrid(301f, 421f, 4, false)
        assertEquals(301f, phone.card.width, .01f)
        assertEquals(301f * 222 / 356, phone.card.height, .01f)
        assertEquals((421f - phone.card.height) / 2, phone.card.top, .01f)
        val roomy = WidgetGrid(250f, 281f, 4, false)
        assertEquals(Area(12f, 52.5f, 238f, 228.5f), roomy.card)
    }

    @Test fun eachZoneBelongsToItsOwnKeyAtEverySize() {
        for (width in 100..500 step 7) for (height in 60..460 step 7) for (count in 0..6) for (openApp in listOf(false, true)) {
            val grid = WidgetGrid(width.toFloat(), height.toFloat(), count, openApp)
            val expected = when {
                grid.size == CardSize.NARROW -> listOf(KeyAction.PlayPause, KeyAction.Roborock, KeyAction.Dock)
                openApp -> controls + KeyAction.OpenApp
                else -> controls + routines(count.coerceAtMost(4))
            }
            assertEquals("$grid", expected, names(grid))
            for ((i, key) in grid.keys.withIndex()) {
                // The zone contains exactly the middle of its own drawn key.
                for ((j, other) in grid.keys.withIndex()) {
                    val x = grid.card.left + (other.drawn.left + other.drawn.right) / 2 * grid.scale
                    val y = grid.card.top + (other.drawn.top + other.drawn.bottom) / 2 * grid.scale
                    val inside = x > key.zone.left && x < key.zone.right && y > key.zone.top && y < key.zone.bottom
                    assertEquals("$grid ${key.action} holds ${other.action}", i == j, inside)
                }
                val zone = key.zone
                assertTrue("$grid $key leaves the card", zone.left >= grid.card.left - .01f && zone.right <= grid.card.right + .01f &&
                    zone.top >= grid.card.top - .01f && zone.bottom <= grid.card.bottom + .01f)
                for (other in grid.keys.drop(i + 1).map { it.zone }) {
                    val overlap = minOf(zone.right, other.right) - maxOf(zone.left, other.left) > .01f &&
                        minOf(zone.bottom, other.bottom) - maxOf(zone.top, other.top) > .01f
                    assertFalse("$grid $key overlaps $other", overlap)
                }
            }
        }
    }

    @Test fun zonesAreLargeEnoughToTapAtThePhonesSizes() {
        for ((width, height) in listOf(150f to 140f, 226f to 281f, 301f to 421f, 376f to 281f)) {
            for (key in WidgetGrid(width, height, 4, false).keys) {
                assertTrue("$width x $height $key", key.zone.width >= 47 && key.zone.height >= 47)
            }
        }
    }

    @Test fun onlyTheFirstFourRoutinesGetAKeyAndFewerShareTheRow() {
        assertEquals(routines(4), names(WidgetGrid(226f, 176f, 7, false)).drop(3))
        val three = WidgetGrid(226f, 176f, 3, false).keys.drop(3).map { it.drawn }
        assertEquals(11f, three.first().left, .01f)
        assertEquals(215f, three.last().right, .01f)
        assertEquals((204f - 10) / 3, three[1].width, .01f)
    }

    @Test fun theWidgetNameLeavesOutTheRoutinesOwnEmoji() {
        fun shown(label: String) = RoutineEntry("d", "VM 🧑🏻‍🍳", label, "🧑", labelEdited = true)
            .let { Labels.widgetName(it, listOf(it)) }
        assertEquals("Kitchen", shown("Kitchen🧑🏻‍🍳"))
        assertEquals("Kitchen", shown("Kitchen 🧑‍🍳"))
        assertEquals("Kitchen 🍝", shown("Kitchen 🍝"))
        assertEquals("🧑🏻‍🍳", shown("🧑🏻‍🍳"))
    }

    @Test fun namesThatCollideKeepTheirEmojiOnTheWidget() {
        val routines = listOf(
            RoutineEntry("a", "VM 🧑‍🍳", "Kitchen", "🧑‍🍳", labelEdited = false),
            RoutineEntry("b", "VM 👨‍🍳", "Kitchen", "👨‍🍳", labelEdited = false),
        )
        assertEquals(listOf("VM 🧑‍🍳", "VM 👨‍🍳"), routines.map { Labels.widgetName(it, routines) })
    }

    private val saved = listOf("a", "b", "c", "d").map { RoutineEntry(it, "VM $it", "", "🧹") }
    private fun keys(loggedIn: Boolean = true, states: Map<String, WidgetState> = emptyMap(), routines: List<RoutineEntry> = saved) =
        widgetKeys(226f, 176f, routines, states, loggedIn, now = 100_000).zones

    @Test fun eachKeyCarriesItsOwnTarget() {
        assertEquals(
            listOf(
                KeyTap.Roborock, KeyTap.Send("playpause"), KeyTap.Send("dock"),
                KeyTap.Send("routine:a"), KeyTap.Send("routine:b"), KeyTap.Send("routine:c"), KeyTap.Send("routine:d"),
            ),
            keys().values.map { it.tap },
        )
    }

    @Test fun theLoggedOutKeyOpensTheApp() {
        val key = keys(loggedIn = false).getValue(KeyAction.OpenApp)
        assertEquals(KeyTap.OpenApp, key.tap)
        assertEquals("Log in", key.face.name)
        assertEquals("Log in", key.description)
    }

    @Test fun aSendingLeftTooLongReadsAsCheckVacuum() {
        val key = keys(states = mapOf("playpause" to WidgetState.sending(0))).getValue(KeyAction.PlayPause)
        assertEquals("Check vacuum", key.face.status.label)
        assertEquals("Play or pause vacuum, Check vacuum", key.description)
    }

    @Test fun aKeyIsReadOutByItsWholeName() {
        val named = RoutineEntry("a", "VM", "Pets 🐶", "🐶", labelEdited = true, iconEdited = true)
        val key = keys(routines = listOf(named)).getValue(KeyAction.Routine(0))
        assertEquals("Pets", key.face.name)
        assertEquals("Start Pets 🐶", key.description)
    }

    @Test fun editingMarksOnlyWhatChangedAsBensOwn() {
        val stored = RoutineEntry("a", "VM corridor", "Corridor", "🚪", labelEdited = false)
        assertEquals(stored, Labels.edited(stored, "Corridor", "Corridor", "🚪"))
        assertEquals(stored.copy(icon = "🧽", iconEdited = true), Labels.edited(stored, "Corridor", "Corridor", "🧽"))
        assertEquals(stored.copy(label = "Hall", labelEdited = true), Labels.edited(stored, "Corridor", " Hall ", "🚪"))
    }

    @Test fun anEmojiIsOneCharacterAsAPersonSeesIt() {
        for (one in listOf("🚪", "⬆️", "🧑🏻‍🍳", "🇮🇹", "1️⃣")) assertTrue(one, Labels.isSingleEmoji(one))
        for (other in listOf("", "a", "🚪🚽", "🚪 ")) assertFalse(other, Labels.isSingleEmoji(other))
    }
}
