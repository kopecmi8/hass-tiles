package io.github.kopecmi8.hasstiles.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.ha.HaException
import io.github.kopecmi8.hasstiles.ha.HaDiscovery
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.HaRestClient
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.Presentation
import kotlinx.coroutines.launch

/** A Material Design Icon in the current content color. */
@Composable
fun MdiIcon(
    name: String,
    contentDescription: String?,
    size: Dp = 24.dp,
    tint: androidx.compose.ui.graphics.Color = LocalContentColor.current,
) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(name, px) { MdiIcons.render(context, name, Color.WHITE, px, null).asImageBitmap() }
    Icon(bitmap = bitmap, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(size))
}

/** The same round, colored icon the widget tile shows. */
@Composable
fun TileIcon(p: Presentation, size: Dp = 40.dp) {
    val context = LocalContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(p.icon, p.color, p.active, px) {
        MdiIcons.render(context, p.icon, p.color, px, MdiIcons.softBackground(p.color, p.active)).asImageBitmap()
    }
    Image(bitmap = bitmap, contentDescription = null, modifier = Modifier.size(size))
}

/**
 * Home and remote address plus the long-lived access token. Each address is tested on its own
 * before saving; one that doesn't answer is fine (you may be away from home) as long as one does.
 * [onSaved] gets a note to show when an address didn't answer or the home one couldn't be verified.
 *
 * The saved token is kept only while the addresses stay the same, so somebody holding the unlocked
 * phone can't point it at their own server. A token typed or pasted here lives only in memory
 * (not in the saved instance state), and the window is kept out of screenshots and recents.
 */
@Composable
fun ServerForm(existing: ServerSettings?, onSaved: (ServerSettings, String?) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var homeUrl by rememberSaveable { mutableStateOf(existing?.homeUrl.orEmpty()) }
    var remoteUrl by rememberSaveable { mutableStateOf(existing?.remoteUrl.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var clipboardCleared by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // A new home address, or a new away one, is a new place for the token to go: ask for it again.
    // Removing the away address sends it nowhere new.
    val home = Settings.normalizeUrl(homeUrl)
    val remote = Settings.normalizeUrl(remoteUrl, defaultScheme = "https")
    val addressChanged = existing != null &&
        (home != existing.homeUrl || (remote.isNotBlank() && remote != existing.remoteUrl))
    val keepsToken = existing?.isConfigured == true && !addressChanged

    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = homeUrl,
            onValueChange = { homeUrl = it; error = null },
            label = { Text(stringResource(R.string.server_url)) },
            placeholder = { Text(ServerSettings.DEFAULT_HOME_URL) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = remoteUrl,
            onValueChange = { remoteUrl = it; error = null },
            label = { Text(stringResource(R.string.server_remote_url)) },
            placeholder = { Text("https://xxxx.ui.nabu.casa") },
            supportingText = if (remoteUrl.trim().startsWith("http://", ignoreCase = true)) {
                { Text(stringResource(R.string.server_remote_http_warning), color = MaterialTheme.colorScheme.error) }
            } else {
                null
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.server_urls_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = token,
            onValueChange = { new ->
                // More than one character at once is a paste (password keyboards commit one at a
                // time). Then the clipboard is read; it isn't on plain typing.
                val pasted = insertedText(token, new).length > 1 && new.length >= MIN_PASTED_TOKEN
                clipboardCleared = pasted && clearClipboardIfIn(context, new)
                token = new
                error = null
            },
            label = { Text(stringResource(R.string.server_token)) },
            placeholder = if (keepsToken) ({ Text(stringResource(R.string.server_token_keep)) }) else null,
            supportingText = when {
                clipboardCleared && token.isNotBlank() -> ({ Text(stringResource(R.string.server_token_clipboard_cleared)) })
                existing?.isConfigured == true && addressChanged && token.isBlank() ->
                    ({ Text(stringResource(R.string.server_token_reenter), color = MaterialTheme.colorScheme.error) })
                else -> null
            },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringResource(R.string.server_token_help),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Button(
            enabled = !busy,
            onClick = {
                // Decided now, not after the network search below: typing into the field meanwhile
                // must not turn the kept token into a "new" one that may go anywhere.
                val usesKeptToken = token.isBlank() && keepsToken
                val finalToken = token.trim().ifBlank { if (keepsToken) existing.token else "" }
                val keptUuid = existing?.homeUuid.orEmpty()
                when {
                    finalToken.isBlank() -> error = resources.getString(R.string.error_token_missing)
                    else -> scope.launch {
                        busy = true
                        try {
                            // Look for the home instance by mDNS first; that sends no token. A local
                            // http address then only ever gets the token from this instance.
                            val instance = if (HaEndpoint.needsVerification(home)) {
                                pickHomeInstance(home, HaDiscovery.discover(context), keptUuid)
                            } else {
                                null
                            }
                            // The kept token goes over plain http only where it went before: the
                            // instance verified then, or the address typed in by hand. An instance
                            // found now for the first time gets it only if the user enters it again.
                            if (usesKeptToken && keptUuid.isBlank() && instance != null &&
                                !(home.isNotBlank() && sameUrl(instance.url, home))
                            ) {
                                error = resources.getString(R.string.error_token_new_home)
                                return@launch
                            }
                            // Somewhere else than the verified instance (a foreign network, nothing
                            // found) the home address is left out and stays verified as it was.
                            val keepVerifiedHome = usesKeptToken && keptUuid.isNotBlank() &&
                                !home.startsWith("https://", ignoreCase = true) && instance?.uuid != keptUuid
                            val homeTarget = if (keepVerifiedHome) null else instance?.url ?: home.ifBlank { null }
                            val targets = buildMap {
                                homeTarget?.let { put(HaEndpoint.Kind.HOME, it) }
                                remote.ifBlank { null }?.let { put(HaEndpoint.Kind.REMOTE, it) }
                            }
                            if (targets.isEmpty()) {
                                error = resources.getString(
                                    if (keepVerifiedHome) R.string.error_home_not_here else R.string.error_default_not_found,
                                )
                                return@launch
                            }

                            val unchecked = ServerSettings(homeUrl = home, remoteUrl = remote, token = finalToken)
                            val results = targets.mapValues { (_, url) ->
                                runCatching { HaRestClient(unchecked, fixedBaseUrl = url).check() }
                            }
                            val failures = results.values.mapNotNull { it.exceptionOrNull() }
                            if (failures.size == results.size) throw failures.firstOrNull { it is HaException } ?: failures.first()
                            if (failures.any { it is HaException.Unauthorized }) throw HaException.Unauthorized()

                            val homeWorks = results[HaEndpoint.Kind.HOME]?.isSuccess == true
                            val homeUuid = when {
                                keepVerifiedHome -> keptUuid
                                homeWorks -> instance?.uuid.orEmpty()
                                else -> ""
                            }
                            val server = unchecked.copy(homeUuid = homeUuid)
                            Settings.saveServer(context, server)
                            HaEndpoint.invalidate()
                            val note = when {
                                keepVerifiedHome -> resources.getString(R.string.server_home_unreachable)
                                homeTarget == null -> resources.getString(R.string.server_home_not_found)
                                !homeWorks -> resources.getString(R.string.server_home_unreachable)
                                server.homeIsUnverifiedHttp && HaEndpoint.needsVerification(server.homeUrl) ->
                                    resources.getString(R.string.server_home_unverified, server.homeUrl)
                                server.homeIsUnverifiedHttp -> resources.getString(R.string.server_home_http_internet, server.homeUrl)
                                results[HaEndpoint.Kind.REMOTE]?.isFailure == true -> resources.getString(R.string.server_remote_unreachable)
                                else -> null
                            }
                            onSaved(server, note)
                        } catch (e: HaException.Unauthorized) {
                            error = resources.getString(R.string.error_unauthorized)
                        } catch (e: HaException.Http) {
                            error = resources.getString(R.string.error_http, e.code)
                        } catch (e: Exception) {
                            error = resources.getString(R.string.error_network, e.message ?: e.javaClass.simpleName)
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        ) {
            if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(stringResource(R.string.server_connect))
        }
    }
}

/** A Home Assistant token is a JWT of some 180 characters; typing doesn't add this much at once. */
private const val MIN_PASTED_TOKEN = 20

/**
 * What a change put into the field: [new] without the start and end it shares with [old]. A new
 * token pasted over an old one shares its JWT header with it, so this can be shorter than the paste.
 */
private fun insertedText(old: String, new: String): String {
    val prefix = old.commonPrefixWith(new).length
    val suffix = old.substring(prefix).commonSuffixWith(new.substring(prefix)).length
    return new.substring(prefix, new.length - suffix)
}

/**
 * After the token was pasted, takes it out of the clipboard, so other apps and the keyboard's
 * clipboard suggestions don't keep offering it. Only when the field's [text] contains what the
 * clipboard holds. Returns whether it did.
 */
private fun clearClipboardIfIn(context: Context, text: String): Boolean {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return false
    val clip = runCatching { clipboard.primaryClip }.getOrNull() ?: return false
    if (clip.itemCount == 0) return false
    val pasted = clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
    if (pasted.length < MIN_PASTED_TOKEN || !text.contains(pasted)) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        clipboard.clearPrimaryClip()
    } else {
        clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
    }
    return true
}

/**
 * Which discovered instance is the home one: the one verified before ([knownUuid]), the one at the
 * typed address, or the only one on the network. With several and no match, none, and the typed
 * address stays unverified.
 */
private fun pickHomeInstance(home: String, instances: List<HaDiscovery.Instance>, knownUuid: String): HaDiscovery.Instance? {
    if (knownUuid.isNotBlank()) instances.firstOrNull { it.uuid == knownUuid }?.let { return it }
    if (home.isBlank()) return instances.singleOrNull()
    return instances.firstOrNull { instance ->
        listOfNotNull(instance.url, instance.internalUrl).any { sameUrl(it, home) }
    } ?: instances.singleOrNull()
}

private fun sameUrl(a: String, b: String) = a.trimEnd('/').equals(b.trimEnd('/'), ignoreCase = true)
