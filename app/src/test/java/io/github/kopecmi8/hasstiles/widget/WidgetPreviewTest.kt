package io.github.kopecmi8.hasstiles.widget

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.kopecmi8.hasstiles.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The widget in the launcher's widget picker. A launcher loads it as it does a widget, which allows only some
 * kinds of views, and where that fails it shows no preview and no error.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [31, 34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetPreviewTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = "en-w411dp-h914dp-xxhdpi")
    fun `a launcher can show the preview`() = assertWhole("Living room")

    @Test
    @Config(qualifiers = "cs-w411dp-h914dp-xxhdpi")
    fun `a launcher can show the preview in Czech`() = assertWhole("Obývák")

    private fun assertWhole(name: String) {
        val parent = FrameLayout(app)
        parent.addView(RemoteViews(app.packageName, R.layout.widget_preview).apply(app, parent))
        // 4x2 cells of a narrow phone.
        val density = app.resources.displayMetrics.density
        val (width, height) = (320 * density).toInt() to (180 * density).toInt()
        parent.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        parent.layout(0, 0, width, height)

        val texts = parent.texts()
        assertEquals(1, texts.count { it.text.toString() == name })
        assertEquals(emptyList<String>(), texts.filter { it.layout.getEllipsisCount(0) > 0 || it.layout.height > it.height }.map { "${it.text}" })
    }

    private fun View.texts(): List<TextView> = when (this) {
        is TextView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).texts() }
        else -> emptyList()
    }
}
