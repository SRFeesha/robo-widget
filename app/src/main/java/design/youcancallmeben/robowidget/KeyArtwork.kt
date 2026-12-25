package design.youcancallmeben.robowidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.ColorRes
import androidx.core.graphics.PathParser
import design.youcancallmeben.robowidget.core.ButtonSnapshot.TileState
import java.util.EnumMap
import kotlin.math.ceil
import kotlin.math.sqrt

/** What just happened to a key; [label] is empty when nothing did. */
internal data class KeyStatus(val state: TileState, val label: String) {
    companion object {
        val Idle = KeyStatus(TileState.IDLE, "")
    }
}

internal fun WidgetState?.keyStatus(now: Long): KeyStatus {
    if (this == null) return KeyStatus.Idle
    val effective = snapshot.effective(now)
    return when {
        effective == TileState.IDLE -> KeyStatus.Idle
        snapshot.state == TileState.SENDING && effective == TileState.FAILED -> KeyStatus(effective, "Check vacuum")
        label == "Log in" -> KeyStatus(effective, "Log in again")
        else -> KeyStatus(effective, label.trimEnd('…'))
    }
}

/** What a key shows. [emoji] is for routines; [name] appears under the icon in the wide card. */
internal data class KeyFace(val name: String = "", val emoji: String = "", val status: KeyStatus = KeyStatus.Idle)

/**
 * One bitmap of the card, bottom to top. A part with a [tint] is only a shape: the launcher colors it,
 * so it follows the wallpaper and light or dark without the app running. FIXED keeps its own colors.
 * A Glance box holds ten children, so there is no room for an eleventh part.
 */
internal enum class CardPart(@ColorRes val tint: Int?) {
    CARD(R.color.widget_card),
    SHADOW(R.color.widget_shadow),
    RING(R.color.widget_ring),
    RIM(R.color.widget_rim),
    FACE(R.color.widget_face),
    PRESSED(R.color.widget_pressed),
    FAILED(R.color.widget_failed),

    /** The light top of an idle face, fading out downwards, and what is written on a failed key. */
    LIGHT(R.color.widget_light),
    INK(R.color.widget_ink),

    /** The red key and its mark, emoji, the orange dot and the words after a success. */
    FIXED(null),
}

internal class CardLayer(val part: CardPart, val bitmap: Bitmap)

/** A card of [pixels] takes at most this many bytes per pixel: four for FIXED and one for every other part. */
private val BYTES_PER_PIXEL = CardPart.entries.sumOf { if (it.tint == null) 4L else 1L }

/** The wide card at 2.67 pixels per dp. */
private const val SHARPEST_PIXELS = 560_000f

/**
 * How many pixels one card may have. Android drops an update whose bitmaps take more than six bytes per
 * screen pixel, and an update holds one card for each size the launcher asks for.
 */
internal fun maxCardPixels(screenPixels: Int, cards: Int): Float =
    minOf(SHARPEST_PIXELS, 6f * screenPixels / (cards * BYTES_PER_PIXEL) * .98f)

/** Draws the card as stacked full-size bitmaps, after key() in docs/explorations/gen_buttons.py. */
internal class KeyArtwork(context: Context, appearance: WidgetAppearance, private val maxPixels: Float = SHARPEST_PIXELS) {
    private val density = appearance.densityDpi / 160f
    private val textScale = appearance.fontScale.coerceAtMost(1.15f)
    private val font = Typeface.create(context.resources.getFont(R.font.inter_medium), 500, false)
    private val sent = rgb("#9A3A0C")

    /** The layers this card needs, bottom to top. All are the size of the whole card. */
    fun layers(grid: WidgetGrid, faces: Map<KeyAction, KeyFace>): List<CardLayer> {
        // An update too big in bytes is dropped whole, so very dense screens get a slightly softer card.
        val sampling = minOf(density * grid.scale, sqrt(maxPixels / (grid.size.width * grid.size.height)))
        val width = ceil(grid.size.width * sampling).toInt()
        val height = ceil(grid.size.height * sampling).toInt()
        val drawn = EnumMap<CardPart, Pair<Bitmap, Canvas>>(CardPart::class.java)
        fun on(part: CardPart) = drawn.getOrPut(part) {
            val config = if (part.tint == null) Bitmap.Config.ARGB_8888 else Bitmap.Config.ALPHA_8
            val bitmap = Bitmap.createBitmap(width, height, config)
            bitmap to Canvas(bitmap).apply { scale(sampling, sampling) }
        }.second
        on(CardPart.CARD).drawRoundRect(0f, 0f, grid.size.width, grid.size.height, 28f, 28f, paint(Color.BLACK))
        for (key in grid.keys) key(::on, grid.size, key, faces[key.action] ?: KeyFace(), sampling)
        return drawn.map { (part, pair) -> CardLayer(part, pair.first) }
    }

    /** Draws one key. On a tinted part only the alpha of the paint counts. */
    private fun key(on: (CardPart) -> Canvas, size: CardSize, key: GridKey, face: KeyFace, sampling: Float) {
        val (x, y) = key.drawn.left to key.drawn.top
        val w = key.drawn.width
        val h = key.drawn.height
        val radius = size.radius
        val state = face.status.state
        val down = state == TileState.SENDING
        val failed = state == TileState.FAILED
        val red = key.action == KeyAction.Roborock
        val press = if (down) 1.5f else 0f

        // The darker of the two shadows; in light mode its tint is what makes it weaker.
        val shadow = paint(rgb("#85000000")).apply {
            // The blur is given in bitmap pixels, not card units.
            maskFilter = BlurMaskFilter(2f * sampling, BlurMaskFilter.Blur.NORMAL)
        }
        on(CardPart.SHADOW).drawRoundRect(RectF(x + 1, y + 2.5f, x + w - 1, y + h + 1.5f), radius, radius, shadow)
        val solid = paint(Color.BLACK)
        on(CardPart.RING).drawRoundRect(RectF(x - .75f, y - .75f, x + w + .75f, y + h + .75f), radius + .75f, radius + .75f, solid)
        on(CardPart.RIM).drawRoundRect(RectF(x, y, x + w, y + h), radius, radius, solid)
        val surface = RectF(x + 2, y + 2 + press, x + w - 2, y + h - 2)
        fun surface(part: CardPart, paint: Paint) = on(part).drawRoundRect(surface, radius - 2, radius - 2, paint)
        fun fade(top: Int, bottom: Int) = paint(Color.WHITE).apply {
            shader = LinearGradient(0f, y + 2, 0f, y + h - 2, top, bottom, Shader.TileMode.CLAMP)
        }
        when {
            failed -> surface(CardPart.FAILED, solid)
            down -> surface(CardPart.PRESSED, solid)
            red -> surface(CardPart.FIXED, fade(rgb("#E90027"), rgb("#C90022")))
            else -> {
                surface(CardPart.FACE, solid)
                surface(CardPart.LIGHT, fade(Color.BLACK, Color.TRANSPARENT))
            }
        }

        val words = words(size, key, face, w)
        // The icon moves up to make room for whatever is written under it.
        val lift = if (words == null) 0f else (if (words.lineCount == 1) 8 else 13) * size.text / 10
        val cx = x + w / 2
        val cy = y + h / 2
        // What is written on a key: light on a failed one, ink otherwise.
        val written = if (failed) CardPart.LIGHT else CardPart.INK
        when (key.action) {
            is KeyAction.Routine -> {
                val emoji = paint(Color.BLACK).apply { textSize = size.icon; textAlign = Paint.Align.CENTER }
                on(CardPart.FIXED).drawText(face.emoji, cx, cy - lift + size.icon * .36f + press, emoji)
            }
            KeyAction.Roborock -> {
                val logo = size.icon * 1.05f / 343 * .95f
                with(on(CardPart.FIXED)) {
                    save()
                    translate(cx - 256.5f * logo, cy + press + 256 * logo)
                    scale(logo * .1f, -logo * .1f)
                    drawPath(PathParser.createPathFromPathData(LOGO), paint(Color.WHITE))
                    restore()
                }
            }
            KeyAction.PlayPause, KeyAction.Dock -> with(on(written)) {
                save()
                translate(cx - size.icon / 2, cy - lift + press - size.icon / 2)
                scale(size.icon / 20, size.icon / 20)
                for ((path, stroke) in if (key.action == KeyAction.Dock) DOCK else PLAY_PAUSE_ICON) {
                    drawPath(PathParser.createPathFromPathData(path), paint(Color.BLACK).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = stroke
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    })
                }
                restore()
            }
            KeyAction.OpenApp -> Unit
        }
        if (words != null) {
            val baseline = if (key.action == KeyAction.OpenApp) cy + size.text * .5f
            else cy - lift + size.icon * .5f + size.text * 1.25f
            with(on(if (state == TileState.SUCCEEDED) CardPart.FIXED else written)) {
                save()
                translate(x + TEXT_INSET, baseline - words.getLineBaseline(0))
                words.draw(this)
                restore()
            }
        }
        if (state == TileState.SUCCEEDED) on(CardPart.FIXED).drawCircle(x + w - 9, y + 9, 3f, paint(rgb("#F26A2A")))
    }

    /**
     * The text on a key: what just happened on up to two lines, or the name on one.
     * Too wide, it gets smaller and then ends in "…".
     */
    internal fun words(size: CardSize, key: GridKey, face: KeyFace, width: Float): StaticLayout? {
        val happened = face.status.label
        val named = size == CardSize.WIDE || key.action == KeyAction.OpenApp
        val value = happened.ifEmpty { if (named) face.name else "" }
        if (value.isEmpty() || key.action == KeyAction.Roborock) return null
        val room = (width - 2 * TEXT_INSET).toInt()
        // Only the words after a success keep their color; the rest are tinted by their layer.
        val color = if (face.status.state == TileState.SUCCEEDED) sent else Color.BLACK
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = font
            textSize = size.text * textScale
            this.color = color
        }
        val smallest = size.text * .8f
        // A reason may wrap between words but never inside one; a name stays on one line.
        val pieces = if (happened.isEmpty()) listOf(value) else value.split(' ')
        fun layout() = StaticLayout.Builder.obtain(value, 0, value.length, paint, room)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .setMaxLines(if (happened.isEmpty()) 1 else 2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setEllipsizedWidth(room)
            .build()
        var text = layout()
        fun StaticLayout.cut() = (0 until lineCount).any { getEllipsisCount(it) > 0 }
        while (paint.textSize > smallest && (pieces.any { paint.measureText(it) > room } || text.cut())) {
            paint.textSize -= .5f
            text = layout()
        }
        return text
    }

    private fun rgb(value: String) = Color.parseColor(value)
    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private companion object {
        const val TEXT_INSET = 2.5f
        val PLAY_PAUSE_ICON = listOf(
            "M2.6 6.5c0-1.5 1.6-2.4 2.9-1.6l5 3.3c1.2.8 1.2 2.7 0 3.5l-5 3.3c-1.3.8-2.9-.1-2.9-1.6z" to 2f,
            "M14.4 5v10M18.2 5v10" to 2.5f,
        )
        val DOCK = listOf(
            "M3.6 9.7c0-.9.4-1.7 1.1-2.2l3.6-2.8c1-.8 2.4-.8 3.4 0l3.6 2.8c.7.5 1.1 1.3 1.1 2.2v3.7c0 1.6-1.2 2.8-2.8 2.8H6.4c-1.6 0-2.8-1.2-2.8-2.8z" to 2f,
        )
        const val LOGO = "M1485 3839 c-91 -89 -165 -165 -165 -170 0 -5 414 -9 943 -9 l942 -1 -171 -167 c-166 -163 -679 -662 -959 -932 -183 -177 -388 -376 -979 -951 -93 -90 -181 -175 -194 -189 -89 -91 -58 -235 61 -285 56 -23 3138 -23 3194 0 119 50 150 194 61 285 -13 14 -266 264 -563 555 -296 292 -550 542 -563 558 -36 38 -34 39 -170 -96 l-123 -122 153 -150 c84 -82 275 -270 424 -417 l272 -268 -1087 0 -1086 0 145 142 c136 134 241 236 620 603 85 83 236 229 335 325 99 96 313 303 475 460 162 157 365 353 450 436 85 83 181 175 214 205 115 107 130 217 39 300 -54 50 -33 49 -1099 49 l-1004 0 -165 -161z"
    }
}
