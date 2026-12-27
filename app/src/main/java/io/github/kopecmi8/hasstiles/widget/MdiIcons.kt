package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.createBitmap
import kotlin.math.hypot

/**
 * Draws Material Design Icons (the `mdi:` set Home Assistant uses) into bitmaps.
 * Widgets can't use custom fonts, so each icon is rendered as a small image, Mushroom-style:
 * a colored glyph on a soft circle of the same color.
 */
object MdiIcons {
    private const val FALLBACK = "help-circle-outline"

    /** How far from the middle an even glyph may reach, how wide or high and how large its text may be, in parts of the circle. */
    private const val MAX_REACH = 0.34f
    private const val MAX_SIDE = 0.62f
    private const val MAX_EVEN = 0.83f

    @Volatile private var typeface: Typeface? = null
    @Volatile private var codepoints: Map<String, Int> = emptyMap()
    @Volatile private var aliasMap: Map<String, List<String>>? = null
    private val cache = LruCache<String, Bitmap>(128)

    fun ensureLoaded(context: Context) {
        if (typeface != null) return
        synchronized(this) {
            if (typeface != null) return
            try {
                val assets = context.applicationContext.assets
                codepoints = assets.open("mdi/codepoints.txt").bufferedReader().useLines { lines ->
                    lines.mapNotNull { line ->
                        val space = line.indexOf(' ')
                        if (space <= 0) null else line.substring(0, space) to line.substring(space + 1).toInt(16)
                    }.toMap()
                }
                typeface = Typeface.createFromAsset(assets, "mdi/materialdesignicons.ttf")
            } catch (e: Exception) {
                Log.e("MdiIcons", "Icon font missing; run the downloadMdi Gradle task", e)
                typeface = Typeface.DEFAULT
            }
        }
    }

    fun has(name: String): Boolean = codepoints.containsKey(name.removePrefix("mdi:"))

    val allNames: Set<String> get() = codepoints.keys

    /** The font's typeface, for drawing glyphs straight as text (the icon picker's grid). */
    fun typeface(context: Context): Typeface {
        ensureLoaded(context)
        return typeface ?: Typeface.DEFAULT
    }

    /** The character that draws [name] in [typeface], or null for an unknown icon. */
    fun glyph(name: String): String? = codepoints[name.removePrefix("mdi:")]?.let { String(Character.toChars(it)) }

    /** Other names for each icon ("couch" for sofa), for searching; loaded on first use. */
    fun aliases(context: Context): Map<String, List<String>> {
        aliasMap?.let { return it }
        synchronized(this) {
            aliasMap?.let { return it }
            val loaded = try {
                context.applicationContext.assets.open("mdi/aliases.txt").bufferedReader().useLines { lines ->
                    lines.mapNotNull { line ->
                        val words = line.split(' ').filter { it.isNotEmpty() }
                        if (words.size < 2) null else words[0] to words.drop(1)
                    }.toMap()
                }
            } catch (e: Exception) {
                Log.e("MdiIcons", "Icon aliases missing; run the updateMdi Gradle task", e)
                emptyMap()
            }
            aliasMap = loaded
            return loaded
        }
    }

    /**
     * @param background circle color behind the glyph, or null for a bare glyph (chips, buttons).
     * @param coveredPx how much of the circle's bottom is covered: the glyph fits above it.
     * @param even sizes and centers each glyph by what is drawn of it, so that wide ones don't crowd the circle
     *   and small ones don't get lost in it. For circles next to app icons.
     */
    fun render(
        context: Context, name: String, color: Int, sizePx: Int, background: Int?, coveredPx: Int = 0, even: Boolean = false,
    ): Bitmap {
        ensureLoaded(context)
        val key = "$name|$color|$sizePx|$background|$coveredPx|$even"
        cache.get(key)?.let { return it }

        val codepoint = codepoints[name.removePrefix("mdi:")] ?: codepoints[FALLBACK] ?: '?'.code
        val text = String(Character.toChars(codepoint))
        val ink = if (even) ink(text) else null
        val bitmap = createBitmap(sizePx, sizePx)
        val canvas = Canvas(bitmap)
        val half = sizePx / 2f

        if (background != null) {
            canvas.drawCircle(half, half, half, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = background })
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = this@MdiIcons.typeface
            textSize = if (background != null) minOf(sizePx * (ink?.fit ?: 0.55f), (sizePx - coveredPx) * 0.75f) else sizePx.toFloat()
            textAlign = Paint.Align.CENTER
            this.color = color
        }
        val metrics = paint.fontMetrics
        // In the middle, or as low as the cover lets it be.
        val middle = minOf(half, sizePx - coveredPx - paint.textSize * 0.55f)
        val x = half - (ink?.centerX ?: 0f) * paint.textSize
        val baseline = middle - (ink?.let { it.centerY * paint.textSize } ?: ((metrics.ascent + metrics.descent) / 2f))
        canvas.drawText(text, x, baseline, paint)

        cache.put(key, bitmap)
        return bitmap
    }

    /** The middle of what a glyph draws, from its origin, and how large the glyph fits a circle: in parts of the text size and of the circle's. */
    private class Ink(val centerX: Float, val centerY: Float, val fit: Float)

    private fun ink(text: String): Ink? {
        val em = 100f
        val path = Path()
        Paint().apply {
            typeface = this@MdiIcons.typeface
            textSize = em
            textAlign = Paint.Align.CENTER
        }.getTextPath(text, 0, text.length, 0f, 0f, path)
        if (path.isEmpty) return null
        // Its corners, not its bounds': a round glyph may be larger than a square one. Each point is a fraction, x and y.
        val points = path.approximate(0.5f).toList().chunked(3)
        val bounds = RectF(points.minOf { it[1] }, points.minOf { it[2] }, points.maxOf { it[1] }, points.maxOf { it[2] })
        val reach = points.maxOf { hypot(it[1] - bounds.centerX(), it[2] - bounds.centerY()) }
        val side = maxOf(bounds.width(), bounds.height())
        if (reach <= 0f) return null
        return Ink(bounds.centerX() / em, bounds.centerY() / em, minOf(MAX_REACH * em / reach, MAX_SIDE * em / side, MAX_EVEN))
    }

    /** The entity's color at about 25 % opacity, laid over the widget: background of a tile that is on. */
    fun tileTint(color: Int): Int = (color and 0x00FFFFFF) or (0x40 shl 24)

    /** Same hue at about 20 % opacity: Mushroom's icon background. */
    fun softBackground(color: Int, active: Boolean): Int =
        if (active) (color and 0x00FFFFFF) or (0x33 shl 24) else 0x26808080
}
