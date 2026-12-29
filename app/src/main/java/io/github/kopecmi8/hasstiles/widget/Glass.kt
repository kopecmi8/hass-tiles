package io.github.kopecmi8.hasstiles.widget

import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider

/**
 * Tiles, chips and the title of a widget the wallpaper shows through ([io.github.kopecmi8.hasstiles.data.Transparency.TILES]):
 * white glass with dark text in the light theme, black with white text in the dark one. The numbers keep the
 * text readable (a contrast of 4.5) over any wallpaper, see GlassTest.
 */
internal object Glass {

    /** How much of the wallpaper the glass covers. The shapes for before Android 12 have it too (widget_glass_r*.xml). */
    const val ALPHA = 0xB3

    /** The same of a tile or chip that is on: thicker glass bears more color with the text still readable. */
    const val ALPHA_ON = 0xD9

    /** The most of the glass that is the color of an entity that is on. */
    private const val MAX_TINT = 0.5f

    private const val CONTRAST = 4.5
    private const val DARK_TEXT = 0xFF1D1B20.toInt()

    /** Fixed colors: the theme's texts are a little gray, which over glass is too little contrast. */
    fun textColor(night: Boolean): Int = if (night) AndroidColor.WHITE else DARK_TEXT

    val text: ColorProvider = ColorProvider(day = Color(textColor(night = false)), night = Color(textColor(night = true)))

    /** The glass without its see-throughness, tinted by the color of an entity that is [on] as much as its text allows. */
    fun color(on: Int?, night: Boolean): Int {
        val glass = if (night) AndroidColor.BLACK else AndroidColor.WHITE
        if (on == null) return glass
        // The wallpaper that takes the most from the text's contrast is as light, or dark, as the text.
        val wallpaper = if (night) AndroidColor.WHITE else AndroidColor.BLACK
        var tint = MAX_TINT
        while (tint > 0) {
            val color = ColorUtils.blendARGB(glass, on or OPAQUE, tint)
            val seen = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(color, ALPHA_ON), wallpaper)
            if (ColorUtils.calculateContrast(textColor(night), seen) >= CONTRAST) return color
            tint -= 0.02f
        }
        return glass
    }

    /** The icon on a circle filled with [color]: white where it can be seen. */
    fun iconOn(color: Int): Int =
        if (ColorUtils.calculateContrast(AndroidColor.WHITE, color or OPAQUE) >= 3) AndroidColor.WHITE else DARK_TEXT

    private const val OPAQUE = 0xFF shl 24
}

/** Like [roundedBackground], of glass; [legacyShape] is as see-through as the glass, and keeps that when tinted. */
internal fun GlanceModifier.glassBackground(on: Int?, @DimenRes radius: Int, @DrawableRes legacyShape: Int): GlanceModifier {
    fun fill(alpha: Int) = ColorProvider(
        day = Color(ColorUtils.setAlphaComponent(Glass.color(on, night = false), alpha)),
        night = Color(ColorUtils.setAlphaComponent(Glass.color(on, night = true), alpha)),
    )
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(fill(if (on != null) Glass.ALPHA_ON else Glass.ALPHA)).cornerRadius(radius)
    } else {
        background(ImageProvider(legacyShape), colorFilter = ColorFilter.tint(fill(0xFF)))
    }
}
