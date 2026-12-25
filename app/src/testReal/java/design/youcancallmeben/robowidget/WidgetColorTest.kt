package design.youcancallmeben.robowidget

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import design.youcancallmeben.robowidget.core.ButtonSnapshot.TileState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** What the launcher shows: each layer tinted with its system color, as ImageView does it. */
internal fun composite(context: Context, layers: List<CardLayer>): Bitmap {
    val card = Bitmap.createBitmap(layers[0].bitmap.width, layers[0].bitmap.height, Bitmap.Config.ARGB_8888)
    for (layer in layers) {
        val paint = Paint()
        layer.part.tint?.let { paint.colorFilter = PorterDuffColorFilter(context.getColor(it), PorterDuff.Mode.SRC_ATOP) }
        Canvas(card).drawBitmap(layer.bitmap, 0f, 0f, paint)
    }
    return card
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetColorTest {
    private val light get() = RuntimeEnvironment.getApplication()
    private val dark: Context
        get() = light.createConfigurationContext(
            Configuration(light.resources.configuration).apply {
                uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or Configuration.UI_MODE_NIGHT_YES
            },
        )

    private val grid = WidgetGrid(226f, 176f, 4, false)
    private fun face(state: TileState, label: String) = KeyFace("Dock", "🧹", KeyStatus(state, label))
    private val sending = face(TileState.SENDING, "Docking")
    private val failed = face(TileState.FAILED, "Check vacuum")
    private val sent = face(TileState.SUCCEEDED, "Sent")
    private val everything = mapOf(
        KeyAction.PlayPause to sending, KeyAction.Dock to failed, KeyAction.Routine(0) to sent,
    )

    private fun layers(faces: Map<KeyAction, KeyFace> = emptyMap(), context: Context = light, dpi: Int = 320, on: WidgetGrid = grid) =
        KeyArtwork(context, WidgetAppearance(1f, dpi)).layers(on, faces)

    @Test fun eachSystemColorHasItsOwnLayerAndOnlyWhenUsed() {
        val idle = listOf(
            CardPart.CARD, CardPart.SHADOW, CardPart.RING, CardPart.RIM, CardPart.FACE, CardPart.LIGHT, CardPart.INK, CardPart.FIXED,
        )
        assertEquals(idle, layers().map { it.part })
        assertEquals(CardPart.entries.toList(), layers(everything).map { it.part })
        // A Glance box holds ten children at most.
        assertTrue(CardPart.entries.size <= 10)
    }

    @Test fun tintedLayersCarryOnlyShapeAndTheFixedOneItsOwnColor() {
        for (layer in layers(everything)) {
            val fixed = layer.part == CardPart.FIXED
            assertEquals("${layer.part}", fixed, layer.part.tint == null)
            assertEquals("${layer.part}", if (fixed) Bitmap.Config.ARGB_8888 else Bitmap.Config.ALPHA_8, layer.bitmap.config)
        }
    }

    @Test fun noBitmapDependsOnLightOrDark() {
        for ((a, b) in layers(everything).zip(layers(everything, dark))) {
            assertTrue("${a.part}", a.bitmap.sameAs(b.bitmap))
        }
    }

    private fun system(context: Context, id: Int) = context.getColor(id)
    private fun mix(a: Int, b: Int) =
        Color.rgb((Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2)

    private fun assertColor(what: String, expected: Int, actual: Int, tolerance: Int = 2) {
        val off = maxOf(
            abs(Color.red(expected) - Color.red(actual)), abs(Color.green(expected) - Color.green(actual)),
            abs(Color.blue(expected) - Color.blue(actual)),
        )
        assertTrue("$what: ${Integer.toHexString(expected)} but ${Integer.toHexString(actual)}", off <= tolerance)
    }

    /** At a point given in card units; the context draws two bitmap pixels per unit. */
    private fun Bitmap.at(x: Float, y: Float) = getPixel((x * 2).toInt(), (y * 2).toInt())
    private fun Bitmap.holds(area: Area, color: Int) = (area.left.toInt() * 2 until area.right.toInt() * 2).any { x ->
        (area.top.toInt() * 2 until area.bottom.toInt() * 2).any { y -> getPixel(x, y) == color }
    }

    @Test fun thePartsTakeTheColorsOfOptionTwo() {
        for ((context, night) in listOf(light to false, dark to true)) {
            fun a2(id: Int) = system(context, id)
            val c10 = a2(android.R.color.system_accent2_10)
            val c50 = a2(android.R.color.system_accent2_50)
            val c100 = a2(android.R.color.system_accent2_100)
            val c200 = a2(android.R.color.system_accent2_200)
            val c900 = a2(android.R.color.system_accent2_900)
            val idle = composite(context, layers(context = context))
            val used = composite(context, layers(everything, context))
            val dock = grid.keys.single { it.action == KeyAction.Dock }.drawn
            val play = grid.keys.single { it.action == KeyAction.PlayPause }.drawn
            val middle = (dock.left + dock.right) / 2

            assertColor("card $night", if (night) c900 else c100, idle.at(40f, 5f))
            assertColor(
                "ring $night", if (night) mix(c900, Color.BLACK) else mix(c200, a2(android.R.color.system_accent2_300)),
                idle.at(dock.left - .6f, dock.top + 36), 5,
            )
            assertColor("rim $night", c200, idle.at(dock.left + 1, dock.top + 36))
            assertColor("face top $night", c50, idle.at(middle, dock.top + 2.5f), 3)
            assertColor("face bottom $night", c10, idle.at(middle, dock.bottom - 2.5f), 3)
            assertColor(
                "pressed $night", mix(c100, c200), used.at((play.left + play.right) / 2, play.bottom - 5), 5,
            )
            assertColor("failed $night", a2(android.R.color.system_accent2_800), used.at(middle, dock.bottom - 5))
            assertTrue("ink $night", idle.holds(dock, c900))
            assertTrue("failed text $night", used.holds(dock, c50))
            assertTrue("sent $night", used.holds(grid.keys[3].drawn, Color.parseColor("#9A3A0C")))
        }
    }

    @Test fun theRoborockKeyAndTheOrangeDotNeverChange() {
        val routine = grid.keys[3].drawn
        val red = grid.keys.single { it.action == KeyAction.Roborock }.drawn
        for (context in listOf(light, dark)) {
            val card = composite(context, layers(everything, context))
            assertColor("red", Color.parseColor("#E20025"), card.at(red.left + 8, red.top + 14), 10)
            assertColor("dot", Color.parseColor("#F26A2A"), card.at(routine.right - 9, routine.top + 9))
        }
    }

    @Test fun anUpdateStaysWellInsideTheBitmapLimit() {
        val wide = WidgetGrid(420f, 300f, 4, false)
        // Android allows six bytes per screen pixel; the launcher asks for a portrait and a landscape card.
        for ((dpi, screen) in listOf(420 to 1080 * 2400, 480 to 1224 * 2700, 560 to 1440 * 3120)) {
            val bytes = layers(everything, dpi = dpi, on = wide).sumOf { it.bitmap.allocationByteCount }
            assertTrue("$dpi dpi: $bytes", 2 * bytes < 6 * screen)
            assertTrue("$dpi dpi: $bytes", 2 * bytes < 6 * 1080 * 2400)
        }
    }

    @Test fun aLauncherThatAsksForMoreSizesGetsSofterCardsThatStillFit() {
        val wide = WidgetGrid(420f, 300f, 4, false)
        for ((width, height) in listOf(1080 to 2400, 1224 to 2700, 720 to 1280)) for (cards in 1..6) {
            val cap = maxCardPixels(width * height, cards)
            val bytes = KeyArtwork(light, WidgetAppearance(1f, 480), cap).layers(wide, everything).sumOf { it.bitmap.allocationByteCount }
            assertTrue("$width x $height, $cards cards: $bytes", cards * bytes.toLong() < 6L * width * height)
        }
        // A phone asks for two, and keeps its sharpness.
        assertEquals(maxCardPixels(1080 * 2400, 1), maxCardPixels(1080 * 2400, 2), 0f)
    }

    @Test fun thePhonesSharpnessIsKeptAndOnlyVeryDenseScreensAreCapped() {
        val wide = WidgetGrid(356f, 222f, 4, false)
        assertEquals(935, layers(dpi = 420, on = wide)[0].bitmap.width)
        assertTrue(layers(dpi = 640, on = wide)[0].bitmap.let { it.width * it.height } < 565_000)
    }
}
