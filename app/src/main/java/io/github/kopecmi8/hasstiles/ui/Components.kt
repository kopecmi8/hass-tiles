package io.github.kopecmi8.hasstiles.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldLabelPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import io.github.kopecmi8.hasstiles.HassTilesApp
import io.github.kopecmi8.hasstiles.R
import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.data.Settings
import io.github.kopecmi8.hasstiles.ha.Demo
import io.github.kopecmi8.hasstiles.ha.HaException
import io.github.kopecmi8.hasstiles.ha.HaDiscovery
import io.github.kopecmi8.hasstiles.ha.HaEndpoint
import io.github.kopecmi8.hasstiles.ha.HaRestClient
import io.github.kopecmi8.hasstiles.ha.HaSignIn
import io.github.kopecmi8.hasstiles.ha.RefreshWorker
import io.github.kopecmi8.hasstiles.widget.MdiIcons
import io.github.kopecmi8.hasstiles.widget.Presentation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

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

/** A warning that is hard to overlook: an icon and [text] on the theme's error color. */
@Composable
fun WarningNotice(text: String, modifier: Modifier = Modifier) = Notice(
    text, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer, modifier,
)

/** The same in amber: nothing failed, but there is something to do. The theme has no such color. */
@Composable
internal fun AttentionNotice(text: String) =
    if (isSystemInDarkTheme()) Notice(text, ComposeColor(0xFF4D3B00), ComposeColor(0xFFFFDF9B)) else Notice(text, ComposeColor(0xFFFFE8B3), ComposeColor(0xFF3F2E00))

@Composable
private fun Notice(text: String, container: ComposeColor, content: ComposeColor, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = container,
            contentColor = content,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MdiIcon("alert", contentDescription = null)
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * What to warn about at the home address in the settings, if anything: the [note] from saving just
 * now, which says it in full, or its short version later on.
 */
@Composable
internal fun homeWarning(server: ServerSettings, note: String?): String? = when {
    server.homeUnconfirmed -> note ?: stringResource(R.string.server_home_unconfirmed_label)
    server.homeIsUnverifiedHttp -> note ?: stringResource(R.string.server_home_unverified_label)
    else -> null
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
 * Home and remote address, and the access: signing in on Home Assistant's own page in the browser
 * ([HaSignIn]), which creates a token, or a long-lived access token pasted by hand. Each address is tested on its own
 * before saving; one that doesn't answer is fine (you may be away from home) as long as one does.
 * [onSaved] gets a note to show when an address didn't answer or the home one couldn't be verified.
 *
 * The saved token is kept only while the addresses stay the same, and goes to a home not verified
 * yet only after the user says they are at home ([HomeConsentDialog]); so does a new one to a home
 * address that never worked, and the login page of a home not verified yet, where the password would
 * go. A token typed or pasted here lives only in memory
 * (not in the saved instance state), and the window is kept out of screenshots and recents.
 */
@Composable
fun ServerForm(existing: ServerSettings?, onSaved: (ServerSettings, String?) -> Unit, modifier: Modifier = Modifier) {
    val leavesDemo = existing?.isDemo == true
    // The demo's address and token are nothing to start from.
    @Suppress("NAME_SHADOWING") val existing = existing?.takeUnless { it.isDemo }
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val homeField = rememberTextFieldState(existing?.homeUrl.orEmpty())
    val homeUrl = homeField.text.toString()
    var remoteUrl by rememberSaveable { mutableStateOf(existing?.remoteUrl.orEmpty()) }
    var token by remember { mutableStateOf("") }
    // Only whether a token was typed survives a rotation (the token itself doesn't), so the form
    // asks for it again instead of quietly falling back to the saved one.
    var tokenTyped by rememberSaveable { mutableStateOf(false) }
    val tokenLost = tokenTyped && token.isEmpty()
    // Signing in is the easier way; pasting a token is there for those who ask for it.
    var pastesToken by rememberSaveable { mutableStateOf(false) }
    var clipboardCleared by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var consent by remember { mutableStateOf<ConsentQuestion?>(null) }
    var doubtful by remember { mutableStateOf<DoubtfulAddress?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    // Which sign-in is this form's, also after it is recreated.
    val formId = rememberSaveable { UUID.randomUUID().toString() }
    LaunchedEffect(homeUrl) { error = null }
    val home = Settings.normalizeUrl(homeUrl)
    val remote = Settings.normalizeUrl(remoteUrl, defaultScheme = "https")
    val addressChanged = ServerFormRules.addressChanged(existing, home, remote)
    // A token Home Assistant rejected is no use to keep: the form asks for a new one.
    val keepsToken = existing?.isConfigured == true && !existing.tokenRejected && !addressChanged && !tokenLost

    val activity = LocalActivity.current
    DisposableEffect(activity) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    // What the app does with tokens it created goes on after the form closes.
    fun inBackground(block: suspend () -> Unit) {
        (context.applicationContext as? HassTilesApp)?.appScope?.launch { block() }
    }

    /** The sign-in this form got an answer to and hasn't saved yet; from now on the caller's to finish. */
    fun takeSignIn(): PendingSignIn? = PendingSignIn.of[formId]
        ?.takeIf { it.token != null }
        ?.also { PendingSignIn.of -= formId }

    /** The token of a sign-in that won't be saved shouldn't stay in Home Assistant, even one still being created. */
    fun discard(signIn: PendingSignIn?) {
        val created = signIn?.token ?: return
        inBackground { runCatching { created.await() }.getOrNull()?.let { HaSignIn.deleteToken(signIn.attempt.baseUrl, it) } }
    }

    // A form recreated when the phone is turned goes on with the sign-in; one that is left gives it up.
    DisposableEffect(activity) {
        onDispose { if (activity?.isChangingConfigurations != true) discard(takeSignIn()) }
    }

    // Finished even when the form closes meanwhile: the settings may be written by then, and their
    // token must not be deleted.
    suspend fun save(server: ServerSettings, note: String?, workingUrl: String?) = withContext(NonCancellable) {
        val signIn = takeSignIn()
        try {
            if (leavesDemo) Demo.clearWidgets(context)
            Settings.saveServer(context, server)
        } catch (e: Exception) {
            discard(signIn)
            throw e
        }
        if (leavesDemo) Demo.end(context)
        if (existing?.tokenFromSignIn == true && existing.token != server.token && workingUrl != null) {
            inBackground { HaSignIn.deleteToken(workingUrl, existing.token, signedInWith = server.token) }
        }
        HaEndpoint.settingsSaved()
        // Without live updates the widgets would keep the old states until the next periodic refresh.
        RefreshWorker.refreshSoon(context)
        onSaved(server, note)
    }

    suspend fun reportingErrors(block: suspend () -> Unit) {
        busy = true
        error = null
        notice = null
        try {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Whatever goes wrong before it is saved, the token isn't left behind.
                discard(takeSignIn())
                throw e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HaException.Unauthorized) {
            error = resources.getString(R.string.error_unauthorized)
        } catch (e: HaException.Redirected) {
            error = resources.getString(R.string.error_redirected, e.from, e.to)
        } catch (e: HaSignIn.Refused) {
            error = resources.getString(R.string.error_sign_in, e.reason ?: "?")
        } catch (e: HaException.Http) {
            error = resources.getString(R.string.error_http, e.code)
        } catch (e: Exception) {
            error = resources.getString(R.string.error_network, e.message ?: e.javaClass.simpleName)
        } finally {
            busy = false
        }
    }

    // Set further down, where the browser's answer needs [connect].
    var openLogin: (PendingSignIn) -> Unit = {}

    // [question]: what the user was asked below, null on the first try. [atHome]: their answer; when
    // they aren't, the home address is saved without sending anything there. [signIn]: gets its token
    // from Home Assistant's login page, which it opens and is called again with the answered [login].
    fun connect(question: ConsentQuestion?, atHome: Boolean = true, signIn: Boolean = false, login: PendingSignIn? = null) {
        // Decided now, not after the network search below: typing into the field meanwhile
        // must not turn the kept token into a "new" one that may go anywhere.
        val usesKeptToken = !signIn && token.isBlank() && keepsToken
        val finalToken = token.trim().ifBlank { if (keepsToken) existing.token else "" }
        val verifiedUuid = ServerFormRules.verifiedUuid(existing, home)
        when {
            finalToken.isBlank() && !signIn -> error = resources.getString(R.string.error_token_missing)
            else -> scope.launch {
                reportingErrors {
                    // Look for the home instance by mDNS first; that sends no token. A local
                    // http address then only ever gets the token from this instance.
                    val instance = if (login != null) {
                        // Decided before the login; asking again could end in another login.
                        login.instance
                    } else if (question != null) {
                        // The one the user agreed to; another search might miss it.
                        question.instance
                    } else if (HaEndpoint.needsVerification(home)) {
                        ServerFormRules.pickHomeInstance(home, HaDiscovery.discover(context), verifiedUuid)
                    } else {
                        null
                    }
                    val decision = login?.decision ?: if (!atHome) {
                        ServerFormRules.Home.None
                    } else {
                        ServerFormRules.home(
                            home, instance, verifiedUuid,
                            // The password is worth as much care as the saved token.
                            asksFirst = usesKeptToken || signIn,
                            // A login page can be faked by anyone who has the address on this network.
                            asksWithoutInstance = signIn && HaEndpoint.needsVerification(home),
                            unconfirmed = ServerFormRules.homeUnconfirmed(existing, home),
                            agreed = question?.consent,
                            asTyped = ServerFormRules.homeAsTyped(existing, home),
                        )
                    }
                    if (decision is ServerFormRules.Home.NeedsConsent) {
                        consent = ConsentQuestion(decision.consent, instance, signIn)
                        return@reportingErrors
                    }
                    // Somewhere else than the verified instance (a foreign network, another
                    // instance, nothing found) the home address is left out and stays verified.
                    val keepVerifiedHome = decision == ServerFormRules.Home.KeepVerified
                    val typedElsewhere = ServerFormRules.typedElsewhere(home, instance, verifiedUuid)
                    val homeTarget = (decision as? ServerFormRules.Home.Test)?.url
                    val targets = buildMap {
                        homeTarget?.let { put(HaEndpoint.Kind.HOME, it) }
                        remote.ifBlank { null }?.let { put(HaEndpoint.Kind.REMOTE, it) }
                    }
                    if (targets.isEmpty()) {
                        error = resources.getString(
                            if (keepVerifiedHome) R.string.error_home_not_here else R.string.error_default_not_found,
                        )
                        return@reportingErrors
                    }

                    if (signIn && login == null) {
                        val loginUrl = HaSignIn.findLogin(targets.values.toList())
                        val attempt = HaSignIn.Attempt(loginUrl, HaSignIn.redirectUri(context.packageName))
                        openLogin(PendingSignIn(attempt, home, remote, instance, decision, atHome))
                        return@reportingErrors
                    }

                    val newToken = login?.token?.await()
                    val unchecked = ServerSettings(
                        homeUrl = home, remoteUrl = remote, token = newToken ?: finalToken,
                        tokenFromSignIn = newToken != null || (usesKeptToken && existing.tokenFromSignIn == true),
                    )
                    val homeKnown = ServerFormRules.homeKnown(home, verifiedUuid)
                    val results = targets.mapValues { (kind, url) ->
                        val known = kind == HaEndpoint.Kind.REMOTE || homeKnown
                        runCatching { HaRestClient(unchecked, fixedBaseUrl = url, recordsRejection = known).check() }
                    }
                    // Caught above when the form is left meanwhile. Its token is being deleted then, so
                    // it mustn't be saved.
                    currentCoroutineContext().ensureActive()
                    val workingUrl = results.entries.firstOrNull { it.value.isSuccess }?.let { targets.getValue(it.key) }
                    val failures = results.values.mapNotNull { it.exceptionOrNull() }
                    if (failures.size == results.size) throw failures.firstOrNull { it is HaException } ?: failures.first()
                    fun refused(kind: HaEndpoint.Kind) = results[kind]?.exceptionOrNull() is HaException.Unauthorized
                    val tokenRefused = ServerFormRules.tokenRefused(
                        homeRefused = refused(HaEndpoint.Kind.HOME),
                        remoteRefused = refused(HaEndpoint.Kind.REMOTE),
                        remoteWorks = results[HaEndpoint.Kind.REMOTE]?.isSuccess == true,
                        homeKnown = homeKnown,
                    )
                    if (tokenRefused) throw HaException.Unauthorized()

                    val homeWorks = results[HaEndpoint.Kind.HOME]?.isSuccess == true
                    // The verified instance isn't here (keepVerifiedHome) counts as not working: it stays verified.
                    // An instance found on another machine than the one tested isn't known to be the
                    // same one. Asking it would take sending it the token.
                    val homeInstance = instance?.takeIf { !typedElsewhere || it.runsAt(home) }
                    val trust = ServerFormRules.homeTrust(existing, home, homeInstance, works = homeWorks, refused = refused(HaEndpoint.Kind.HOME))
                    val server = unchecked.copy(homeUuid = trust.uuid, homeAsTyped = trust.asTyped, homeUnconfirmed = trust.unconfirmed)
                    fun redirect(kind: HaEndpoint.Kind) = results[kind]?.exceptionOrNull() as? HaException.Redirected
                    fun redirectNote(kind: HaEndpoint.Kind) =
                        redirect(kind)?.let { resources.getString(R.string.server_saved_redirected, it.from, it.to) }
                    val homeNote = when {
                        keepVerifiedHome && instance != null && !usesKeptToken ->
                            resources.getString(R.string.server_home_other_instance)
                        keepVerifiedHome -> resources.getString(R.string.server_home_unreachable)
                        !atHome -> when {
                            trust.unconfirmed -> resources.getString(R.string.server_home_unconfirmed_label)
                            home.isBlank() -> resources.getString(R.string.server_home_missing)
                            else -> null
                        }
                        homeTarget == null -> resources.getString(R.string.server_home_not_found)
                        trust.unconfirmed -> listOfNotNull(
                            redirectNote(HaEndpoint.Kind.HOME),
                            resources.getString(R.string.server_home_unconfirmed, home),
                        ).joinToString(" ")
                        !homeWorks -> redirectNote(HaEndpoint.Kind.HOME) ?: resources.getString(R.string.server_home_unreachable)
                        else -> null
                    }
                    val httpNote = when {
                        !server.homeIsUnverifiedHttp -> null
                        HaEndpoint.needsVerification(server.homeUrl) -> resources.getString(R.string.server_home_unverified, server.homeUrl)
                        else -> resources.getString(R.string.server_home_http_internet, server.homeUrl)
                    }
                    val remoteNote = if (results[HaEndpoint.Kind.REMOTE]?.isFailure == true) {
                        redirectNote(HaEndpoint.Kind.REMOTE) ?: resources.getString(R.string.server_remote_unreachable)
                    } else {
                        null
                    }
                    val note = listOfNotNull(homeNote, httpNote, remoteNote).joinToString(" ").ifEmpty { null }
                    if (ServerFormRules.asksAboutHome(existing, home, homeTarget != null, homeWorks, trust.unconfirmed)) {
                        doubtful = DoubtfulAddress(
                            server, note, workingUrl, home = true,
                            redirect = redirect(HaEndpoint.Kind.HOME),
                            foundUrl = instance?.url?.takeIf { typedElsewhere },
                        )
                    } else if (ServerFormRules.asksAboutRemote(existing, remote, works = results[HaEndpoint.Kind.REMOTE]?.isSuccess == true)) {
                        doubtful = DoubtfulAddress(server, note, workingUrl, home = false, redirect = redirect(HaEndpoint.Kind.REMOTE))
                    } else {
                        save(server, note, workingUrl)
                    }
                }
            }
        }
    }

    // The sign-in to go on with, once in each form: a recreated one may find it already answered, or
    // get the answer as soon as the launcher below is there.
    var answered by remember { mutableStateOf(PendingSignIn.of[formId]?.takeIf { it.token != null }) }
    val goesOnWith = answered
    LaunchedEffect(goesOnWith) {
        val pending = goesOnWith ?: return@LaunchedEffect
        if (pending.home == home && pending.remote == remote) {
            connect(null, pending.atHome, signIn = true, login = pending)
        } else {
            // Edited while the token was being checked: it isn't for these addresses.
            discard(takeSignIn())
            notice = resources.getString(R.string.sign_in_cancelled)
        }
    }
    val login = rememberLauncherForActivityResult(SignInActivity.Contract()) { returned ->
        busy = false
        // None when Android ended the app meanwhile.
        val pending = PendingSignIn.of[formId]
        val code = returned?.let { pending?.attempt?.codeFrom(it) }
        val app = context.applicationContext as? HassTilesApp
        if (pending == null || code == null || app == null || pending.home != home || pending.remote != remote) {
            PendingSignIn.of -= formId
            notice = resources.getString(R.string.sign_in_cancelled)
        } else {
            // Not in the form's scope: the code works once, and a token created while the form is
            // recreated would be lost.
            pending.token = app.appScope.async { HaSignIn.createToken(pending.attempt, code) }
            answered = pending
        }
    }
    openLogin = {
        PendingSignIn.of[formId] = it
        login.launch(it.attempt.pageUrl)
    }

    consent?.let {
        HomeConsentDialog(
            url = it.consent.url,
            signIn = it.signIn,
            onConfirm = { consent = null; connect(it, signIn = it.signIn) },
            // Only with another address to connect through.
            onAway = if (remote.isBlank()) null else ({ consent = null; connect(it, atHome = false, signIn = it.signIn) }),
            onDismiss = { consent = null },
        )
    }

    doubtful?.let { asked ->
        DoubtfulAddressDialog(
            url = if (asked.home) asked.server.homeUrl else asked.server.remoteUrl,
            home = asked.home,
            redirect = asked.redirect,
            foundUrl = asked.foundUrl,
            // Only fills the field: the token goes there when the user connects again.
            onUseFound = { discard(takeSignIn()); doubtful = null; homeField.setTextAndPlaceCursorAtEnd(it) },
            onSaveAnyway = {
                doubtful = null
                scope.launch { reportingErrors { save(asked.server, asked.note, asked.workingUrl) } }
            },
            onDismiss = { discard(takeSignIn()); doubtful = null },
        )
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            state = homeField,
            // Minimized even when empty, so the default address shows without tapping the field.
            labelPosition = TextFieldLabelPosition.Attached(alwaysMinimize = true),
            label = { Text(stringResource(R.string.server_url)) },
            placeholder = { Text(ServerSettings.DEFAULT_HOME_URL) },
            lineLimits = TextFieldLineLimits.SingleLine,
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
        val savesKept = keepsToken && !pastesToken && ServerFormRules.worthSaving(existing, remote)
        if (savesKept) {
            OutlinedButton(enabled = !busy, onClick = { connect(null) }) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.save))
            }
        }
        // Said here rather than at the token, which someone who signed in has never seen. What went wrong
        // comes first, next to the button to try again with; for a pasted token that is Connect.
        val problem = notice ?: error.takeIf { !pastesToken }
        when {
            problem != null -> WarningNotice(problem)
            token.isNotBlank() -> Unit
            existing?.tokenRejected == true -> WarningNotice(stringResource(R.string.server_token_rejected))
            existing?.isConfigured == true && addressChanged -> AttentionNotice(stringResource(R.string.server_token_reenter))
        }
        Button(enabled = !busy, onClick = { connect(null, signIn = true) }) {
            if (busy && !pastesToken && !savesKept) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text(stringResource(R.string.sign_in))
        }
        Text(
            text = buildAnnotatedString {
                append(stringResource(R.string.sign_in_help))
                append(' ')
                withLink(LinkAnnotation.Url(ACCESS_URL, TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary)))) {
                    append(stringResource(R.string.sign_in_more))
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (pastesToken) {
            OutlinedTextField(
                value = token,
                onValueChange = { new ->
                    // The clipboard is read only on a paste, not on plain typing.
                    clipboardCleared = ServerFormRules.looksPasted(token, new) && clearClipboardIfIn(context, new)
                    tokenTyped = new.isNotEmpty()
                    token = new
                    error = null
                },
                label = { Text(stringResource(R.string.server_token)) },
                placeholder = if (keepsToken) ({ Text(stringResource(R.string.server_token_keep)) }) else null,
                supportingText = when {
                    clipboardCleared && token.isNotBlank() -> ({ Text(stringResource(R.string.server_token_clipboard_cleared)) })
                    tokenLost -> ({ Text(stringResource(R.string.server_token_lost), color = MaterialTheme.colorScheme.error) })
                    else -> ({ Text(stringResource(R.string.server_token_help)) })
                },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            TextButton(onClick = { pastesToken = true }) { Text(stringResource(R.string.paste_token)) }
        }
        if (pastesToken) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            Button(enabled = !busy, onClick = { connect(null) }) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.server_connect))
            }
        }
        // Not over addresses saved before, even when their token can't be read any more.
        if (!leavesDemo && existing?.homeUrl.isNullOrBlank() && existing?.remoteUrl.isNullOrBlank()) {
            HorizontalDivider()
            OutlinedButton(enabled = !busy, onClick = {
                scope.launch { reportingErrors { withContext(NonCancellable) { onSaved(Demo.start(context), null) } } }
            }) { Text(stringResource(R.string.demo_start)) }
            Text(
                text = stringResource(R.string.demo_start_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** What access the app needs and how it keeps it, with the advice to use a separate user. */
private const val ACCESS_URL = "https://github.com/kopecmi8/hass-tiles/blob/main/docs/access-token.md"

/**
 * Asks whether the token, or at a [signIn] the password, may go to [url], where no home instance has
 * been verified yet. [onAway]
 * saves the settings without trying it.
 */
@Composable
internal fun HomeConsentDialog(url: String, signIn: Boolean, onConfirm: () -> Unit, onAway: (() -> Unit)?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_consent_title)) },
        text = { Text(stringResource(if (signIn) R.string.home_consent_sign_in else R.string.home_consent_text, url)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.home_consent_ok)) } },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            onAway?.let { TextButton(onClick = it) { Text(stringResource(R.string.home_consent_away)) } }
        },
    )
}

/**
 * Settings ready to be saved with an address that didn't answer: the [home] one or the away one.
 * [redirect]: where it leads instead. [foundUrl]: a Home Assistant found on this network instead of
 * the home one.
 */
private class DoubtfulAddress(
    val server: ServerSettings,
    val note: String?,
    /** The address that did answer. */
    val workingUrl: String?,
    val home: Boolean,
    val redirect: HaException.Redirected?,
    val foundUrl: String? = null,
)

/** Where the user is asked to send the token or, at a [signIn], the password, and the instance found there. */
private class ConsentQuestion(val consent: ServerFormRules.Consent, val instance: HaDiscovery.Instance?, val signIn: Boolean)

/** A sign-in, from opening the browser until its token is saved, with the form as it was. */
private class PendingSignIn(
    val attempt: HaSignIn.Attempt,
    val home: String,
    val remote: String,
    val instance: HaDiscovery.Instance?,
    val decision: ServerFormRules.Home,
    val atHome: Boolean,
) {
    /** Being created since the browser returned. */
    var token: Deferred<String>? = null

    companion object {
        /**
         * By the form's id: two may be open, in the app and in a widget's settings. Kept outside the form,
         * which starts anew when the phone is turned meanwhile. In memory only.
         */
        val of = mutableMapOf<String, PendingSignIn>()
    }
}

/**
 * One address works, the other one ([url]) doesn't: it is mistyped, or can't be reached from here.
 * Asked before saving, so a wrong address isn't quietly kept.
 */
@Composable
internal fun DoubtfulAddressDialog(
    url: String,
    home: Boolean,
    redirect: HaException.Redirected?,
    foundUrl: String?,
    onUseFound: (String) -> Unit,
    onSaveAnyway: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { MdiIcon("alert", null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(if (home) R.string.home_doubtful_title else R.string.remote_doubtful_title)) },
        text = {
            Text(
                when {
                    redirect != null -> stringResource(R.string.error_redirected, redirect.from, redirect.to)
                    !home -> stringResource(R.string.remote_doubtful_text, url)
                    foundUrl != null -> stringResource(R.string.home_doubtful_found, url, foundUrl)
                    else -> stringResource(R.string.home_doubtful_text, url)
                },
            )
        },
        confirmButton = {
            if (foundUrl != null) {
                TextButton(onClick = { onUseFound(foundUrl) }) { Text(stringResource(R.string.home_doubtful_use_found)) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.address_doubtful_fix)) }
        },
        dismissButton = { TextButton(onClick = onSaveAnyway) { Text(stringResource(R.string.address_doubtful_save)) } },
    )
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
    if (!ServerFormRules.clipboardHoldsPastedToken(text, pasted)) return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        clipboard.clearPrimaryClip()
    } else {
        clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
    }
    return true
}
