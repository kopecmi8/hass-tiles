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

    /** How much of the glass is the color of an entity that is on. */
    private const val TINT = 0.2f

    private const val DARK_TEXT = 0xFF1D1B20.toInt()

    /** Fixed colors: the theme's texts are a little gray, which over glass is too little contrast. */
    fun textColor(night: Boolean): Int = if (night) AndroidColor.WHITE else DARK_TEXT

    val text: ColorProvider = ColorProvider(day = Color(textColor(night = false)), night = Color(textColor(night = true)))

    /** The glass without its see-throughness, tinted by the color of an entity that is [on]. */
    fun color(on: Int?, night: Boolean): Int {
        val glass = if (night) AndroidColor.BLACK else AndroidColor.WHITE
        return if (on == null) glass else ColorUtils.blendARGB(glass, on or OPAQUE, TINT)
    }

    /** The icon on a circle filled with [color]: white where it can be seen. */
    fun iconOn(color: Int): Int =
        if (ColorUtils.calculateContrast(AndroidColor.WHITE, color or OPAQUE) >= 3) AndroidColor.WHITE else DARK_TEXT

    private const val OPAQUE = 0xFF shl 24
}

/** Like [roundedBackground], of glass; [legacyShape] is see-through and keeps that when tinted. */
internal fun GlanceModifier.glassBackground(on: Int?, @DimenRes radius: Int, @DrawableRes legacyShape: Int): GlanceModifier {
    fun fill(alpha: Int) = ColorProvider(
        day = Color(ColorUtils.setAlphaComponent(Glass.color(on, night = false), alpha)),
        night = Color(ColorUtils.setAlphaComponent(Glass.color(on, night = true), alpha)),
    )
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(fill(Glass.ALPHA)).cornerRadius(radius)
    } else {
        background(ImageProvider(legacyShape), colorFilter = ColorFilter.tint(fill(0xFF)))
    }
}
