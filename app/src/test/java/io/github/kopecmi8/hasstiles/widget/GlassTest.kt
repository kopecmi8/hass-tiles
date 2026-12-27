package io.github.kopecmi8.hasstiles.widget

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlassTest {

    @Test
    fun `text on glass is readable over any wallpaper, also on that of an entity that is on`() {
        // A light can have any color; the corners of the color cube are the extremes.
        val colors = listOf(null) + (0 until 8).map { Color.rgb(it / 4 * 255, it / 2 % 2 * 255, it % 2 * 255) }
        for (night in listOf(false, true)) for (on in colors) for (wallpaper in listOf(Color.BLACK, Color.WHITE)) {
            val glass = ColorUtils.setAlphaComponent(Glass.color(on, night), Glass.ALPHA)
            val seen = ColorUtils.compositeColors(glass, wallpaper)
            val contrast = ColorUtils.calculateContrast(Glass.textColor(night), seen)
            assertTrue("$contrast at night=$night on=$on wallpaper=$wallpaper", contrast >= 4.5)
        }
    }

    @Test
    fun `an icon can be seen on its circle in any color`() {
        for (hue in 0 until 360 step 10) for (light in listOf(0.2f, 0.5f, 0.8f)) {
            val color = ColorUtils.HSLToColor(floatArrayOf(hue.toFloat(), 1f, light))
            assertTrue("hue $hue, $light", ColorUtils.calculateContrast(Glass.iconOn(color), color) >= 3)
        }
    }
}
