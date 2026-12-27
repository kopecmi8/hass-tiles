package io.github.kopecmi8.hasstiles.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.createBitmap

/**
 * Draws Material Design Icons (the `mdi:` set Home Assistant uses) into bitmaps.
 * Widgets can't use custom fonts, so each icon is rendered as a small image, Mushroom-style:
 * a colored glyph on a soft circle of the same color.
 */
object MdiIcons {
    private const val FALLBACK = "help-circle-outline"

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
     * @param glyph how large the glyph is on its circle.
     */
    fun render(
        context: Context, name: String, color: Int, sizePx: Int, background: Int?, coveredPx: Int = 0, glyph: Float = 0.55f,
    ): Bitmap {
        ensureLoaded(context)
        val key = "$name|$color|$sizePx|$background|$coveredPx|$glyph"
        cache.get(key)?.let { return it }

        val codepoint = codepoints[name.removePrefix("mdi:")] ?: codepoints[FALLBACK] ?: '?'.code
        val bitmap = createBitmap(sizePx, sizePx)
        val canvas = Canvas(bitmap)
        val half = sizePx / 2f

        if (background != null) {
            canvas.drawCircle(half, half, half, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = background })
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = this@MdiIcons.typeface
            textSize = if (background != null) minOf(sizePx * glyph, (sizePx - coveredPx) * 0.75f) else sizePx.toFloat()
            textAlign = Paint.Align.CENTER
            this.color = color
        }
        val metrics = paint.fontMetrics
        // In the middle, or as low as the cover lets it be.
        val middle = minOf(half, sizePx - coveredPx - paint.textSize * 0.55f)
        val baseline = middle - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(String(Character.toChars(codepoint)), half, baseline, paint)

        cache.put(key, bitmap)
        return bitmap
    }

    /** The entity's color at about 25 % opacity, laid over the widget: background of a tile that is on. */
    fun tileTint(color: Int): Int = (color and 0x00FFFFFF) or (0x40 shl 24)

    /** Same hue at about 20 % opacity: Mushroom's icon background. */
    fun softBackground(color: Int, active: Boolean): Int =
        if (active) (color and 0x00FFFFFF) or (0x33 shl 24) else 0x26808080
}
