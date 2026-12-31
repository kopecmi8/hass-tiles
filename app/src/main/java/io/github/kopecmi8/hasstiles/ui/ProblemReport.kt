package io.github.kopecmi8.hasstiles.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.ha.HaRestClient
import io.github.kopecmi8.hasstiles.ha.LiveStatusHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** How long to wait for Home Assistant's version; without it, its field in the form stays empty. */
private const val VERSION_WAIT_MS = 3_000L

/** Opens the form for reporting a bug, see [problemReportUrl]. */
internal suspend fun CoroutineScope.reportProblem(context: Context, appVersion: String?) {
    val url = problemReportUrl(appVersion, LiveStatusHolder.haVersion ?: askVersion(context))
    val view = Intent(Intent.ACTION_VIEW, url)
    // To a browser even when the GitHub app opens GitHub's links: it may drop what the link fills in.
    // The selector decides who gets the intent, and only a browser opens just any page.
    val inBrowser = Intent(view).apply {
        selector = Intent(Intent.ACTION_VIEW, Uri.fromParts("https", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
    }
    runCatching { context.startActivity(inBrowser) }.onFailure { runCatching { context.startActivity(view) } }
}

/** Without a live connection nothing has said the version yet: live updates are off, or there is no widget. */
private suspend fun CoroutineScope.askVersion(context: Context): String? {
    // On its own, as a request on its way can't be cancelled: the form doesn't wait for it to end.
    val asked = async {
        runCatching {
            Settings.server(context).takeIf { it.isConfigured }?.let { HaRestClient(it).version() }
        }.getOrNull()
    }
    return withTimeoutOrNull(VERSION_WAIT_MS) { asked.await() }
}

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
