package design.youcancallmeben.robowidget

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.util.SizeF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LocalAppWidgetOptions
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as actionStartAppIntent
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.absolutePadding
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.unit.ColorProvider
import design.youcancallmeben.robowidget.core.Labels
import design.youcancallmeben.robowidget.core.RoutineEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class RoboWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = RoboWidget()
}

class RoboWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialRoutines = Graph.settings.routines.first()
        val initialStates = Graph.settings.tiles.first()
        val initiallyLoggedIn = withContext(Dispatchers.IO) { Graph.repo.session() != null }
        val appIntent = context.packageManager.getLaunchIntentForPackage("com.roborock.smart")
            ?: Intent(context, MainActivity::class.java)
        provideContent {
            val routines by Graph.settings.routines.collectAsState(initialRoutines)
            val states by Graph.settings.tiles.collectAsState(initialStates)
            val sessionPresent by Graph.secrets.sessionPresent.collectAsState()
            KeyWidget(routines, states, sessionPresent ?: initiallyLoggedIn, appIntent)
        }
    }
}

internal sealed interface KeyTap {
    data class Send(val target: String) : KeyTap
    data object Roborock : KeyTap
    data object OpenApp : KeyTap
}

/** One key: what is drawn on it, what a screen reader says, and what a tap does. */
internal class KeyZone(val face: KeyFace, val description: String, val tap: KeyTap)

internal class WidgetKeys(val grid: WidgetGrid, val zones: Map<KeyAction, KeyZone>)

internal fun widgetKeys(
    width: Float, height: Float, routines: List<RoutineEntry>, states: Map<String, WidgetState>, loggedIn: Boolean, now: Long,
): WidgetKeys {
    val shown = if (loggedIn) routines.filter { it.visible }.take(WidgetGrid.MAX_ROUTINES) else emptyList()
    val standIn = when {
        !loggedIn -> "Log in"
        shown.isEmpty() -> "Choose routines"
        else -> null
    }
    val grid = WidgetGrid(width, height, shown.size, standIn != null)
    fun zone(tap: KeyTap, face: KeyFace, name: String = face.name) =
        KeyZone(face, if (face.status.label.isEmpty()) name else "$name, ${face.status.label}", tap)
    fun send(target: String, name: String, spoken: String, emoji: String = "") = zone(
        KeyTap.Send(target),
        KeyFace(name, emoji, states[target].keyStatus(now)),
        spoken,
    )
    return WidgetKeys(grid, grid.keys.associate { key ->
        key.action to when (val action = key.action) {
            KeyAction.PlayPause -> send(PLAY_PAUSE, "Play / Pause", "Play or pause vacuum")
            KeyAction.Dock -> send("dock", "Dock", "Dock vacuum")
            is KeyAction.Routine -> shown[action.index].let { routine ->
                send(
                    ROUTINE_PREFIX + routine.id, Labels.widgetName(routine, routines),
                    "Start ${Labels.displayName(routine, routines)}", Labels.emoji(routine),
                )
            }
            KeyAction.Roborock -> zone(KeyTap.Roborock, KeyFace("Open the Roborock app"))
            KeyAction.OpenApp -> zone(KeyTap.OpenApp, KeyFace(standIn.orEmpty()))
        }
    })
}

// Glance marks its color-resource ColorProvider as internal, but offers no other way to have the launcher look a color up.
@SuppressLint("RestrictedApi")
@Composable
private fun KeyWidget(routines: List<RoutineEntry>, states: Map<String, WidgetState>, loggedIn: Boolean, appIntent: Intent) {
    val context = LocalContext.current
    val appearance by Graph.widgetAppearance.collectAsState()
    // One card is built for every size the launcher asks for; a phone asks for two.
    @Suppress("DEPRECATION")
    val cards = LocalAppWidgetOptions.current.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        ?.distinct()?.size?.takeIf { it > 0 } ?: 2
    val screen = context.resources.displayMetrics
    val maxPixels = maxCardPixels(screen.widthPixels * screen.heightPixels, cards)
    val artwork = remember(appearance, maxPixels) { KeyArtwork(context, appearance, maxPixels) }
    val keys = widgetKeys(
        LocalSize.current.width.value, LocalSize.current.height.value, routines, states, loggedIn, System.currentTimeMillis(),
    )
    val grid = keys.grid
    val faces = keys.zones.mapValues { it.value.face }
    val layers = remember(artwork, grid, faces) { artwork.layers(grid, faces) }
    val density = context.resources.displayMetrics.density
    fun snap(dp: Float) = (dp * density).roundToInt() / density
    // No background: whatever surrounds the card is see-through and does nothing.
    Box(GlanceModifier.fillMaxSize()) {
        At(grid.width, snap(grid.card.left), snap(grid.card.top), snap(grid.card.width)) {
            val layer = GlanceModifier.width(snap(grid.card.width).dp).height(snap(grid.card.height).dp)
            Box(layer) {
                for (drawn in layers) {
                    Image(
                        ImageProvider(drawn.bitmap), null, layer,
                        contentScale = ContentScale.FillBounds,
                        // A color resource: the launcher looks it up, with its own wallpaper and light or dark.
                        colorFilter = drawn.part.tint?.let { ColorFilter.tint(ColorProvider(it)) },
                    )
                }
            }
        }
        for (key in grid.keys) {
            val zone = keys.zones.getValue(key.action)
            val description = zone.description
            val action = when (val tap = zone.tap) {
                is KeyTap.Send -> sendAction(tap.target)
                KeyTap.Roborock -> actionStartAppIntent(appIntent)
                KeyTap.OpenApp -> actionStartActivity<MainActivity>()
            }
            val width = snap(key.zone.right) - snap(key.zone.left)
            At(grid.width, snap(key.zone.left), snap(key.zone.top), width) {
                Box(
                    GlanceModifier.width(width.dp).height((snap(key.zone.bottom) - snap(key.zone.top)).dp)
                        .semantics { contentDescription = description }.clickable(action),
                ) {}
            }
        }
    }
}

private fun sendAction(target: String) = actionRunCallback<TapWidgetAction>(actionParametersOf(targetParameter to target))

/** Places [content] from the left edge, whatever the layout direction. */
@Composable
internal fun At(widgetWidth: Float, left: Float, top: Float, width: Float, content: @Composable () -> Unit) {
    val right = (widgetWidth - left - width).coerceAtLeast(0f)
    Box(
        GlanceModifier.fillMaxWidth().absolutePadding(left = left.coerceAtLeast(0f).dp, top = top.coerceAtLeast(0f).dp, right = right.dp),
    ) { content() }
}
