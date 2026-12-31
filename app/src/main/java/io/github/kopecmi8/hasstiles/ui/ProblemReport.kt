package io.github.kopecmi8.hasstiles.ui

import android.net.Uri
import android.os.Build
import androidx.core.net.toUri

/**
 * The form for reporting a bug on GitHub, with the versions filled in. Nothing is sent by opening it
 * but what is in the link; the person sees it in the form and can change it before posting.
 * What isn't known is left out, so its field stays empty and the form asks for it.
 */
internal fun problemReportUrl(
    appVersion: String?,
    haVersion: String?,
    androidVersion: String = Build.VERSION.RELEASE,
    phone: String = phoneName(Build.MANUFACTURER, Build.MODEL),
): Uri = "$SOURCE_URL/issues/new".toUri().buildUpon()
    .appendQueryParameter("template", "bug_report.yml")
    .apply {
        // The ids of the fields in .github/ISSUE_TEMPLATE/bug_report.yml.
        listOf(
            "app-version" to appVersion,
            "ha-version" to haVersion,
            "android-version" to androidVersion,
            "phone" to phone,
        ).forEach { (field, value) -> if (!value.isNullOrBlank()) appendQueryParameter(field, value) }
    }
    .build()

/** "Google Pixel 9"; some makers have their name in the model already ("HTC One"). */
internal fun phoneName(manufacturer: String, model: String): String =
    if (model.startsWith(manufacturer, ignoreCase = true)) model
    else "${manufacturer.replaceFirstChar(Char::uppercaseChar)} $model".trim()

internal const val SOURCE_URL = "https://github.com/kopecmi8/hass-tiles"
