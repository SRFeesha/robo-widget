package design.youcancallmeben.robowidget

import android.app.Application
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.glance.layout.Box
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import design.youcancallmeben.robowidget.core.ButtonSnapshot.TileState
import design.youcancallmeben.robowidget.core.Outcome
import design.youcancallmeben.robowidget.core.MqttTransport
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.eclipse.paho.mqttv5.common.MqttException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReliabilityTest {
    private val context get() = RuntimeEnvironment.getApplication()

    /** The only test that touches the production store files, so nothing has them cached. */
    @Test fun damagedStoreFilesDoNotBlockSending() = runBlocking {
        val directory = File(context.filesDir, "datastore").apply { mkdirs() }
        for (name in listOf("settings", "send_attempts", "send_taps")) {
            File(directory, "$name.preferences_pb").writeText("\u0007 not a preferences file")
        }
        val settings = DataStoreSettings(context)
        assertEquals(emptyList<Any>(), settings.currentRoutines())
        settings.recordTap("pause", 1, 1)
        assertFalse(settings.has("job"))
        settings.put("job")
        assertTrue(settings.has("job"))
    }

    @Test fun onlyNetworkErrorsReadAsNoInternet() = runTest {
        suspend fun reason(error: Exception) =
            (MqttTransport(fixtureSession()) { FakeMqtt().apply { connection = { throw error } } }.exchange("app_pause")
                as Outcome.Refused).reason
        assertEquals("Failed", reason(IllegalStateException("fixture")))
        assertEquals("Failed", reason(NullPointerException()))
        assertEquals("No internet", reason(java.net.UnknownHostException()))
        assertEquals("No internet", reason(java.net.ConnectException()))
        assertEquals("No internet", reason(MqttException(32103)))
    }

    @Test fun longStatusStaysInsideItsKey() {
        val artwork = KeyArtwork(context, WidgetAppearance(1.3f, 320))
        for ((width, height) in listOf(150f to 140f, 226f to 176f, 356f to 222f)) {
            val grid = WidgetGrid(width, height, 4, false)
            for (key in grid.keys.filter { it.action != KeyAction.Roborock }) {
                val idle = composite(context, artwork.layers(grid, emptyMap()))
                val failed = composite(context, artwork.layers(grid, mapOf(key.action to KeyFace(status = KeyStatus(TileState.FAILED, "Too late, tap again")))))
                val pixel = 2 * grid.scale // bitmap pixels per card unit
                for (x in 0 until idle.width) for (y in 0 until idle.height) {
                    val outside = x < (key.drawn.left - 1) * pixel || x > (key.drawn.right + 1) * pixel ||
                        y < (key.drawn.top - 1) * pixel || y > (key.drawn.bottom + 1) * pixel
                    if (outside) assertEquals("$key spills at $x,$y", idle.getPixel(x, y), failed.getPixel(x, y))
                }
            }
        }
    }

    @Test fun theLongestReasonIsReadInFull() {
        for (fontScale in listOf(1f, 1.15f, 1.3f)) {
            val artwork = KeyArtwork(context, WidgetAppearance(fontScale, 320))
            for ((width, height) in listOf(150f to 140f, 226f to 176f, 356f to 222f)) {
                val grid = WidgetGrid(width, height, 4, false)
                for (key in grid.keys.filter { it.action != KeyAction.Roborock }) {
                    val face = KeyFace("Dock", status = KeyStatus(TileState.FAILED, "Too late, tap again"))
                    val text = artwork.words(grid.size, key, face, key.drawn.width)!!
                    val cut = (0 until text.lineCount).any { text.getEllipsisCount(it) > 0 }
                    assertFalse("$fontScale ${grid.size} $key", cut || text.getLineEnd(text.lineCount - 1) < text.text.length)
                }
            }
        }
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    @Test fun tapZonesStayWhereTheyAreDrawnInRightToLeftLanguages() = runBlocking {
        val rtl = context.createConfigurationContext(
            Configuration(context.resources.configuration).apply { setLocale(Locale("ar")) },
        )
        assertEquals(View.LAYOUT_DIRECTION_RTL, rtl.resources.configuration.layoutDirection)
        val views = GlanceRemoteViews().compose(rtl, DpSize(200.dp, 100.dp)) {
            At(200f, 10f, 20f, 50f) {
                Box(GlanceModifier.width(50.dp).height(40.dp).semantics { contentDescription = "zone" }) {}
            }
        }.remoteViews
        val host = FrameLayout(rtl).apply { layoutDirection = View.LAYOUT_DIRECTION_RTL }
        host.addView(views.apply(rtl, host))
        host.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, 400, 200)
        fun find(view: View, x: Int): Int? {
            if (view.contentDescription == "zone") return x
            if (view !is ViewGroup) return null
            return (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), x + view.getChildAt(it).left) }
        }
        assertEquals(20, find(host, 0))
    }
}
