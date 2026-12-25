package design.youcancallmeben.robowidget

/** What a key does when tapped. Only the first three kinds ever send anything. */
internal sealed interface KeyAction {
    data object PlayPause : KeyAction
    data object Dock : KeyAction
    data class Routine(val index: Int) : KeyAction
    data object Roborock : KeyAction

    /** The one wide key that stands in for the routines: "Log in" or "Choose routines". */
    data object OpenApp : KeyAction
}

internal data class Area(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** A key as drawn, in card units, and its tap zone, in the widget's dp. */
internal data class GridKey(val action: KeyAction, val drawn: Area, val zone: Area)

internal enum class CardSize(
    val width: Float, val height: Float, val margin: Float, val gap: Float, val rowGap: Float,
    val radius: Float, val icon: Float, val text: Float,
) {
    NARROW(146f, 176f, 11f, 6f, 6f, 14f, 26f, 10f),
    DEFAULT(226f, 176f, 11f, 5f, 9f, 14f, 26f, 10f),
    WIDE(356f, 222f, 14f, 8f, 13f, 18f, 34f, 12.5f),
}

/**
 * The widget's geometry, per docs/explorations/gen_tiles.py. The card keeps its
 * landscape shape: scaled down to fit, never up, and centred in the space the
 * launcher gives, with nothing around it.
 *
 * [routines] is how many routine keys there are; zero with [openApp] false leaves the row empty.
 */
internal data class WidgetGrid(val width: Float, val height: Float, val routines: Int, val openApp: Boolean) {
    val size = when {
        width < 200 -> CardSize.NARROW
        width < 300 -> CardSize.DEFAULT
        else -> CardSize.WIDE
    }
    val scale = minOf(1f, width / size.width, height / size.height)
    val card = Area(
        (width - size.width * scale) / 2, (height - size.height * scale) / 2,
        (width + size.width * scale) / 2, (height + size.height * scale) / 2,
    )

    val keys: List<GridKey> = if (size == CardSize.NARROW) narrowKeys() else twoRows()

    private fun narrowKeys(): List<GridKey> {
        val m = size.margin
        val g = size.gap
        val w = (size.width - 2 * m - g) / 2
        val h = (size.height - 2 * m - g) / 2
        val below = m + h + g
        return listOf(
            key(KeyAction.PlayPause, m, m, size.width - 2 * m, h, bottom = g),
            key(KeyAction.Roborock, m, below, w, h, right = g, top = g),
            key(KeyAction.Dock, m + w + g, below, w, h, left = g, top = g),
        )
    }

    private fun twoRows(): List<GridKey> {
        val m = size.margin
        val g = size.gap
        val rows = size.rowGap
        val h = (size.height - 2 * m - rows) / 2
        val column = (size.width - 2 * m - 3 * g) / 4
        val below = m + h + rows
        val top = listOf(
            key(KeyAction.Roborock, m, m, column, h, right = g, bottom = rows),
            key(KeyAction.PlayPause, m + column + g, m, 2 * column + g, h, left = g, right = g, bottom = rows),
            key(KeyAction.Dock, m + 3 * (column + g), m, column, h, left = g, bottom = rows),
        )
        if (openApp) return top + key(KeyAction.OpenApp, m, below, size.width - 2 * m, h, top = rows)
        val count = routines.coerceAtMost(MAX_ROUTINES)
        val w = (size.width - 2 * m - (count - 1) * g) / count.coerceAtLeast(1)
        return top + List(count) { i ->
            key(
                KeyAction.Routine(i), m + i * (w + g), below, w, h,
                left = if (i > 0) g else 0f, right = if (i < count - 1) g else 0f, top = rows,
            )
        }
    }

    /** [left], [top], [right] and [bottom] are the gaps to neighbours; a zone takes half of each. */
    private fun key(
        action: KeyAction, x: Float, y: Float, w: Float, h: Float,
        left: Float = 0f, top: Float = 0f, right: Float = 0f, bottom: Float = 0f,
    ) = GridKey(
        action,
        Area(x, y, x + w, y + h),
        Area(
            card.left + (x - left / 2) * scale, card.top + (y - top / 2) * scale,
            card.left + (x + w + right / 2) * scale, card.top + (y + h + bottom / 2) * scale,
        ),
    )

    companion object {
        const val MAX_ROUTINES = 4
    }
}
