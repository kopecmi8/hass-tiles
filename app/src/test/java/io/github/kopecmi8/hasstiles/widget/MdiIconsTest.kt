package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.graphics.Color
import androidx.core.graphics.get
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MdiIconsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `even glyphs are centered and reach about as far on their circles, whatever their shape`() {
        for (name in listOf("motion-sensor", "sofa-outline", "gate", "garage", "faucet", "lightbulb", "home-export-outline")) {
            val icon = MdiIcons.render(app, "mdi:$name", Color.BLACK, SIZE, Color.TRANSPARENT, even = true)
            val ink = (0 until SIZE).flatMap { x -> (0 until SIZE).map { y -> x to y } }.filter { (x, y) -> Color.alpha(icon[x, y]) > 128 }
            val centerX = (ink.minOf { it.first } + ink.maxOf { it.first } + 1) / 2f
            val centerY = (ink.minOf { it.second } + ink.maxOf { it.second } + 1) / 2f
            assertTrue("$name is centered at $centerX, $centerY", abs(centerX - SIZE / 2f) <= 1.5f && abs(centerY - SIZE / 2f) <= 1.5f)
            val reach = ink.maxOf { (x, y) -> hypot(x + 0.5f - SIZE / 2f, y + 0.5f - SIZE / 2f) } / (SIZE / 2f)
            assertTrue("$name reaches $reach of the circle", reach in 0.55f..0.71f)
        }
    }

    private companion object {
        const val SIZE = 200
    }
}
