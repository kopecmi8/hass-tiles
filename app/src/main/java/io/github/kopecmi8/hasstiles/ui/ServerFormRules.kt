package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.ha.HaDiscovery
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * The decisions [ServerForm] makes about where the token may go, kept free of Android and Compose
 * so they can be unit tested. [home] and [remote] are normalized addresses
 * ([io.github.kopecmi8.hasstiles.data.Settings.normalizeUrl]).
 */
internal object ServerFormRules {

    /** A Home Assistant token is a JWT of some 180 characters; typing doesn't add this much at once. */
    const val MIN_PASTED_TOKEN = 20

    fun homeChanged(existing: ServerSettings?, home: String): Boolean =
        existing == null || home != existing.homeUrl

    /**
     * A new home address, or a new away one, is a new place for the token to go, so the saved token
     * isn't reused. Removing the away address sends it nowhere new.
     */
    fun addressChanged(existing: ServerSettings?, home: String, remote: String): Boolean =
        existing != null && (homeChanged(existing, home) || (remote.isNotBlank() && remote != existing.remoteUrl))

    /**
     * Whether saving with the saved token, without signing in again, would do anything: the away address
     * was removed, or the home one is still to be found or tried at home.
     */
    fun worthSaving(existing: ServerSettings, remote: String): Boolean =
        remote != existing.remoteUrl || existing.homeUnconfirmed || existing.homeIsUnverifiedHttp ||
            (existing.homeUrl.isBlank() && existing.homeUuid.isBlank())

    /**
     * The home instance verified before, which still stands while the home address is the same,
     * whether the token is kept or entered again. A changed home address starts over.
     */
    fun verifiedUuid(existing: ServerSettings?, home: String): String =
        if (homeChanged(existing, home)) "" else existing?.homeUuid.orEmpty()

    /** Whether [home] was saved as an address that never worked, and still is the same one. */
    fun homeUnconfirmed(existing: ServerSettings?, home: String): Boolean =
        !homeChanged(existing, home) && existing?.homeUnconfirmed == true

    /** [ServerSettings.homeAsTyped], which stands as long as [verifiedUuid] does. */
    fun homeAsTyped(existing: ServerSettings?, home: String): Boolean =
        verifiedUuid(existing, home).isNotBlank() && existing?.homeAsTyped == true

    /**
     * Which discovered instance is the home one: the one verified before ([verifiedUuid]), the one
     * at the typed address, or the only one on the network. With several and no match, none, and
     * the typed address stays unverified.
     */
    fun pickHomeInstance(home: String, instances: List<HaDiscovery.Instance>, verifiedUuid: String): HaDiscovery.Instance? {
        if (verifiedUuid.isNotBlank()) instances.firstOrNull { it.uuid == verifiedUuid }?.let { return it }
        if (home.isBlank()) return instances.singleOrNull()
        return instances.firstOrNull { instance ->
            listOfNotNull(instance.url, instance.internalUrl).any { sameUrl(it, home) }
        } ?: instances.singleOrNull()
    }

    /**
     * Whether [home] is a typed IP address that the first-time [instance] doesn't announce. Then the
     * typed address is tested as typed: the only instance on this network may be somebody else's,
     * and a mistyped address must not pass as verified. A name can't be told apart like this (it may
     * well lead to [instance]), and an instance verified before may have got a new address. An
     * address typed without its port still means the instance there; one that isn't an address at
     * all (a port of 81234) means nobody.
     */
    fun typedElsewhere(home: String, instance: HaDiscovery.Instance?, verifiedUuid: String): Boolean {
        if (instance == null || verifiedUuid.isNotBlank() || home.isBlank()) return false
        val typed = home.toHttpUrlOrNull() ?: return true
        val host = typed.host
        val isIp = ':' in host || host.split('.').let { parts -> parts.size == 4 && parts.all { it.toIntOrNull() != null } }
        if (!isIp || instance.internalUrl?.let { sameUrl(it, home) } == true) return false
        val ports = setOf(HttpUrl.defaultPort("http"), instance.url.toHttpUrlOrNull()?.port)
        return !instance.runsAt(home) || typed.port !in ports
    }

    sealed interface Home {
        /** Test the token against this home address. */
        data class Test(val url: String) : Home

        /** Leave the home address out: the verified instance isn't here; keep it verified. */
        data object KeepVerified : Home

        /** For a home not seen working before: the user has to say it's theirs. */
        data class NeedsConsent(val consent: Consent) : Home

        /** No home address to test (nothing found and none typed). */
        data object None : Home
    }

    /** The user's word that the token may go to [url], and to the instance [uuid] found there. */
    data class Consent(val url: String, val uuid: String)

    /**
     * Where the token may go to reach the home instance. Over https the certificate proves who
     * answers. Over plain http only the verified instance gets it; without one, the instance found
     * now (or the address typed in by hand) does. What [asksFirst], the saved token or a password,
     * goes to a first-time instance, and any token to a saved address that never worked ([unconfirmed]), only once the user [agreed]
     * to exactly that: the network may be a stranger's. [asksWithoutInstance]: also when nothing was
     * found to tell whose the address is. [asTyped]: see [ServerSettings.homeAsTyped].
     */
    fun home(
        home: String,
        instance: HaDiscovery.Instance?,
        verifiedUuid: String,
        asksFirst: Boolean,
        asksWithoutInstance: Boolean = false,
        unconfirmed: Boolean = false,
        agreed: Consent? = null,
        asTyped: Boolean = false,
    ): Home {
        if (verifiedUuid.isNotBlank() && !home.startsWith("https://", ignoreCase = true) && instance?.uuid != verifiedUuid) {
            return Home.KeepVerified
        }
        val found = when {
            instance == null || typedElsewhere(home, instance, verifiedUuid) -> null
            asTyped && verifiedUuid.isNotBlank() -> instance.urlAsTyped(home)
            else -> instance.url
        }
        val url = found ?: home.ifBlank { null } ?: return Home.None
        val consent = Consent(url, instance?.uuid.orEmpty())
        val asks = verifiedUuid.isBlank() && (unconfirmed || asksWithoutInstance || (asksFirst && instance != null))
        return if (asks && agreed != consent) Home.NeedsConsent(consent) else Home.Test(url)
    }

    /**
     * Whether a 401 from the home address says something about the token: only when it is known to be
     * Home Assistant. An unverified http address may be a router or a NAS that wants its own login.
     */
    fun homeKnown(home: String, verifiedUuid: String): Boolean =
        verifiedUuid.isNotBlank() || home.startsWith("https://", ignoreCase = true)

    /**
     * Whether the save stops because the token was refused. An unknown home address ([homeKnown])
     * that refuses a token the away address takes just isn't the user's Home Assistant.
     */
    fun tokenRefused(homeRefused: Boolean, remoteRefused: Boolean, remoteWorks: Boolean, homeKnown: Boolean): Boolean =
        remoteRefused || (homeRefused && (homeKnown || !remoteWorks))

    /** What is saved about who answers at the home address, see [ServerSettings]. */
    data class HomeTrust(val uuid: String, val unconfirmed: Boolean, val asTyped: Boolean = false)

    /**
     * What to remember about the home address once the settings were tested. [works]: it answered and
     * took the token. An instance verified before ([verifiedUuid]) stays verified when it doesn't
     * answer now. A plain-http address that never worked is unconfirmed; one that did when it was
     * saved before is not, even if it doesn't answer right now (a VPN that is off).
     * Unless it [refused] the token the away address took: then something else is there now, and using
     * it would mark the token as rejected.
     */
    fun homeTrust(
        existing: ServerSettings?,
        home: String,
        instance: HaDiscovery.Instance?,
        works: Boolean,
        refused: Boolean = false,
    ): HomeTrust {
        val uuid = if (works) instance?.uuid.orEmpty() else verifiedUuid(existing, home)
        val workedBefore = !homeChanged(existing, home) && existing?.homeUnconfirmed == false && existing.homeChecked && !refused
        val unconfirmed = !works && uuid.isBlank() && !workedBefore && home.startsWith("http://", ignoreCase = true)
        val asTyped = uuid.isNotBlank() &&
            (homeAsTyped(existing, home) || (works && typedElsewhere(home, instance, verifiedUuid(existing, home))))
        return HomeTrust(uuid, unconfirmed, asTyped)
    }

    /**
     * Whether to ask before saving a home address that didn't answer when it was tested ([works]):
     * the user may be away, or it may be mistyped, and the app can't tell which. Not again for one
     * that worked before.
     */
    fun asksAboutHome(existing: ServerSettings?, home: String, tested: Boolean, works: Boolean, unconfirmed: Boolean): Boolean =
        home.isNotBlank() && tested && !works && (unconfirmed || homeChanged(existing, home))

    /**
     * The same for the away address, which the home one worked without. Asked only for a new one: it
     * may be down for now, or the router doesn't let its own public address be reached from inside.
     */
    fun asksAboutRemote(existing: ServerSettings?, remote: String, works: Boolean): Boolean =
        remote.isNotBlank() && !works && remote != existing?.remoteUrl

    /**
     * What a change put into the field: [new] without the start and end it shares with [old]. A new
     * token pasted over an old one shares its JWT header with it, so this can be shorter than the paste.
     */
    fun insertedText(old: String, new: String): String {
        val prefix = old.commonPrefixWith(new).length
        val suffix = old.substring(prefix).commonSuffixWith(new.substring(prefix)).length
        return new.substring(prefix, new.length - suffix)
    }

    /** More than one character at once is a paste: password keyboards commit one at a time. */
    fun looksPasted(old: String, new: String): Boolean =
        insertedText(old, new).length > 1 && new.length >= MIN_PASTED_TOKEN

    /** Whether the token field holds what the clipboard does, so the clipboard should be cleared. */
    fun clipboardHoldsPastedToken(field: String, clipboard: String): Boolean {
        val pasted = clipboard.trim()
        return pasted.length >= MIN_PASTED_TOKEN && field.contains(pasted)
    }

    fun sameUrl(a: String, b: String): Boolean = a.trimEnd('/').equals(b.trimEnd('/'), ignoreCase = true)
}
