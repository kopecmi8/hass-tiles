package io.github.kopecmi8.hasstiles.widget

import android.os.Build
import androidx.annotation.DimenRes
import androidx.annotation.DrawableRes
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.action.NoRippleOverride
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

/**
 * The touch feedback for a view with [roundedBackground]: Android 12+ clips Glance's own ripple to
 * the rounded view; before that it would be a square over the rounded shape, so [legacyRipple], a
 * ripple masked with the same corners, is used instead.
 */
internal fun roundedRipple(@DrawableRes legacyRipple: Int): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) NoRippleOverride else legacyRipple
