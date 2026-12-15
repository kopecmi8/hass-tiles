package io.github.kopecmi8.hasstiles.ui

import android.graphics.Color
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
 * [onSaved] gets a note to show when an address didn't answer.
 */
@Composable
fun ServerForm(existing: ServerSettings?, onSaved: (ServerSettings, String?) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var homeUrl by rememberSaveable { mutableStateOf(existing?.homeUrl.orEmpty()) }
    var remoteUrl by rememberSaveable { mutableStateOf(existing?.remoteUrl.orEmpty()) }
    var token by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val keepsToken = existing?.isConfigured == true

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
            onValueChange = { token = it; error = null },
            label = { Text(stringResource(R.string.server_token)) },
            placeholder = if (keepsToken) ({ Text(stringResource(R.string.server_token_keep)) }) else null,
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
                val finalToken = token.trim().ifBlank { if (keepsToken) existing.token else "" }
                when {
                    finalToken.isBlank() -> error = resources.getString(R.string.error_token_missing)
                    else -> scope.launch {
                        busy = true
                        val home = Settings.normalizeUrl(homeUrl)
                        val remote = Settings.normalizeUrl(remoteUrl, defaultScheme = "https")
                        try {
                            // Look for the home instance by mDNS first; that sends no token. A local
                            // http address then only ever gets the token from this instance.
                            val instance = if (HaEndpoint.needsVerification(home)) {
                                pickHomeInstance(home, HaDiscovery.discover(context))
                            } else {
                                null
                            }
                            val homeTarget = instance?.url ?: home.ifBlank { null }
                            val targets = buildMap {
                                homeTarget?.let { put(HaEndpoint.Kind.HOME, it) }
                                remote.ifBlank { null }?.let { put(HaEndpoint.Kind.REMOTE, it) }
                            }
                            if (targets.isEmpty()) {
                                error = resources.getString(R.string.error_default_not_found)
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
                            val server = unchecked.copy(homeUuid = if (homeWorks) instance?.uuid.orEmpty() else "")
                            Settings.saveServer(context, server)
                            HaEndpoint.invalidate()
                            val note = when {
                                homeTarget == null -> resources.getString(R.string.server_home_not_found)
                                !homeWorks -> resources.getString(R.string.server_home_unreachable)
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

/**
 * Which discovered instance is the home one: the one at the typed address, or the only one on the
 * network. With several and no match, none, and the typed address stays unverified.
 */
private fun pickHomeInstance(home: String, instances: List<HaDiscovery.Instance>): HaDiscovery.Instance? {
    if (home.isBlank()) return instances.singleOrNull()
    val target = home.trimEnd('/').lowercase()
    return instances.firstOrNull { instance ->
        listOfNotNull(instance.url, instance.internalUrl).any { it.trimEnd('/').lowercase() == target }
    } ?: instances.singleOrNull()
}
