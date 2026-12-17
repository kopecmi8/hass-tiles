package io.github.kopecmi8.hasstiles.widget

import android.os.Build
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.unit.ColorProvider

/**
 * A background of [color] with rounded corners. Android 12+ rounds the view itself; before that a
 * widget view can't be clipped (Glance ignores cornerRadius there), so the color is drawn as
 * [legacyShape], a white rounded rectangle with the same [radius] dimension, tinted.
 */
internal fun GlanceModifier.roundedBackground(
    color: ColorProvider,
    @DimenRes radius: Int,
    @DrawableRes legacyShape: Int,
): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(color).cornerRadius(radius)
    } else {
        background(ImageProvider(legacyShape), colorFilter = ColorFilter.tint(color))
    }
