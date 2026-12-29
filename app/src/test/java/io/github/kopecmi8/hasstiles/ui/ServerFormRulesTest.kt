package io.github.kopecmi8.hasstiles.ui

import io.github.kopecmi8.hasstiles.data.ServerSettings
import io.github.kopecmi8.hasstiles.ha.HaDiscovery
import io.github.kopecmi8.hasstiles.ui.ServerFormRules.Consent
import io.github.kopecmi8.hasstiles.ui.ServerFormRules.Home
import io.github.kopecmi8.hasstiles.ui.ServerFormRules.HomeTrust
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFormRulesTest {

    private val home = instance("home-uuid", "http://192.168.1.10:8123")
    private val stranger = instance("stranger-uuid", "http://192.168.1.10:8123")
    private val test = instance("test-uuid", "http://192.168.1.20:8123")

    private fun instance(uuid: String, url: String, internalUrl: String? = null) =
        HaDiscovery.Instance(uuid = uuid, name = uuid, url = url, internalUrl = internalUrl, externalUrl = null)

    private fun saved(homeUrl: String = "", remoteUrl: String = "", homeUuid: String = "") =
        ServerSettings(homeUrl = homeUrl, remoteUrl = remoteUrl, token = "saved-token", homeUuid = homeUuid)

    // When the saved token may be reused (K1)

    @Test
    fun `same addresses keep the saved token`() {
        val existing = saved(homeUrl = "http://192.168.1.10:8123", remoteUrl = "https://ha.example.com")
        assertFalse(ServerFormRules.addressChanged(existing, "http://192.168.1.10:8123", "https://ha.example.com"))
    }

    @Test
    fun `a new home address asks for the token`() {
        val existing = saved(homeUrl = "http://192.168.1.10:8123")
        assertTrue(ServerFormRules.addressChanged(existing, "http://192.168.1.99:8123", ""))
    }

    @Test
    fun `typing the default home address counts as a change`() {
        assertTrue(ServerFormRules.addressChanged(saved(), "http://homeassistant.local:8123", ""))
    }

    @Test
    fun `a new or changed away address asks for the token`() {
        assertTrue(ServerFormRules.addressChanged(saved(), "", "https://evil.example"))
        assertTrue(ServerFormRules.addressChanged(saved(remoteUrl = "https://ha.example.com"), "", "https://evil.example"))
    }

    @Test
    fun `removing the away address keeps the saved token`() {
        assertFalse(ServerFormRules.addressChanged(saved(remoteUrl = "https://ha.example.com"), "", ""))
    }

    @Test
    fun `first setup has nothing to reuse`() {
        assertFalse(ServerFormRules.addressChanged(null, "", ""))
        assertTrue(ServerFormRules.homeChanged(null, ""))
    }

    // Which instance is verified

    @Test
    fun `the verified instance stands while the home address is the same`() {
        assertEquals("home-uuid", ServerFormRules.verifiedUuid(saved(homeUuid = "home-uuid"), ""))
    }

    @Test
    fun `a changed home address starts verification over`() {
        assertEquals("", ServerFormRules.verifiedUuid(saved(homeUuid = "home-uuid"), "http://192.168.1.20:8123"))
    }

    @Test
    fun `the verified instance is picked by uuid among several`() {
        assertSame(home, ServerFormRules.pickHomeInstance("", listOf(test, home), "home-uuid"))
    }

    @Test
    fun `without a verified instance several are ambiguous`() {
        assertNull(ServerFormRules.pickHomeInstance("", listOf(test, home), ""))
    }

    @Test
    fun `a typed address picks the instance announcing it`() {
        assertSame(test, ServerFormRules.pickHomeInstance("http://192.168.1.20:8123", listOf(home, test), ""))
        val internal = instance("i", "http://10.0.0.5:8123", internalUrl = "http://ha.lan:8123/")
        assertSame(internal, ServerFormRules.pickHomeInstance("http://HA.lan:8123", listOf(home, internal), ""))
    }

    @Test
    fun `a single instance is taken when nothing else decides`() {
        assertSame(home, ServerFormRules.pickHomeInstance("", listOf(home), ""))
    }

    @Test
    fun `a typed IP address the only instance doesn't announce is tested as typed`() {
        assertTrue(ServerFormRules.typedElsewhere("http://192.168.1.250:8123", home, ""))
        assertTrue(ServerFormRules.typedElsewhere("http://192.168.1.10:8124", home, ""))
        assertTrue(ServerFormRules.typedElsewhere("http://[fd00::1]:8123", home, ""))
        assertTrue(ServerFormRules.typedElsewhere("http://192.168.1.250", home, ""))
        // Not an address: the port is a typo.
        assertTrue(ServerFormRules.typedElsewhere("http://192.168.1.10:81234", home, ""))
    }

    @Test
    fun `the instance's other addresses are its own`() {
        val wired = home.copy(hosts = setOf("192.168.1.10", "192.168.1.11", "fd00::1"))
        assertFalse(ServerFormRules.typedElsewhere("http://192.168.1.11:8123", wired, ""))
        assertFalse(ServerFormRules.typedElsewhere("http://[fd00:0:0:0:0:0:0:1]:8123", wired, ""))
        assertTrue(ServerFormRules.typedElsewhere("http://192.168.1.12:8123", wired, ""))
    }

    @Test
    fun `another port is tested as typed, but on the same machine it is the same instance`() {
        val proxy = "http://192.168.1.10:8080"
        assertTrue(ServerFormRules.typedElsewhere(proxy, home, ""))
        assertTrue(home.runsAt(proxy))
        assertFalse(home.runsAt("http://192.168.1.250:8123"))
        assertFalse(home.runsAt("http://192.168.1.10:81234"))
    }

    @Test
    fun `an IP address typed without its port means the instance there`() {
        assertFalse(ServerFormRules.typedElsewhere("http://192.168.1.10", home, ""))
        assertEquals(Home.Test(home.url), ServerFormRules.home("http://192.168.1.10", home, "", asksFirst = false))
    }

    @Test
    fun `a refusal by an unknown home address doesn't outweigh the away one`() {
        fun refused(home: Boolean, remote: Boolean, remoteWorks: Boolean, known: Boolean) =
            ServerFormRules.tokenRefused(home, remote, remoteWorks, known)
        assertFalse(refused(home = true, remote = false, remoteWorks = true, known = false))
        assertTrue(refused(home = true, remote = false, remoteWorks = true, known = true))
        assertTrue(refused(home = true, remote = false, remoteWorks = false, known = false))
        assertTrue(refused(home = false, remote = true, remoteWorks = false, known = false))
        assertFalse(refused(home = false, remote = false, remoteWorks = true, known = true))
    }

    @Test
    fun `only a verified or https home address is known to be Home Assistant`() {
        assertTrue(ServerFormRules.homeKnown("", "home-uuid"))
        assertTrue(ServerFormRules.homeKnown("https://ha.example.com", ""))
        assertFalse(ServerFormRules.homeKnown("http://192.168.1.1", ""))
    }

    @Test
    fun `an announced address, a name or a verified instance is not elsewhere`() {
        assertFalse(ServerFormRules.typedElsewhere("http://192.168.1.10:8123", home, ""))
        val internal = instance("i", "http://192.168.1.10:8123", internalUrl = "http://10.0.0.5:8123/")
        assertFalse(ServerFormRules.typedElsewhere("http://10.0.0.5:8123", internal, ""))
        assertFalse(ServerFormRules.typedElsewhere("http://homeassistant.local:8123", home, ""))
        assertFalse(ServerFormRules.typedElsewhere("", home, ""))
        // Its address may have changed since.
        assertFalse(ServerFormRules.typedElsewhere("http://192.168.1.250:8123", home, "home-uuid"))
        assertFalse(ServerFormRules.typedElsewhere("http://192.168.1.250:8123", null, ""))
    }

    // Where the token may go

    @Test
    fun `the verified instance gets the token`() {
        assertEquals(Home.Test(home.url), ServerFormRules.home("", home, "home-uuid", asksFirst = true))
        assertEquals(Home.Test(home.url), ServerFormRules.home("", home, "home-uuid", asksFirst = false))
    }

    @Test
    fun `another instance never gets the token while one is verified, even a token entered again`() {
        assertEquals(Home.KeepVerified, ServerFormRules.home("", stranger, "home-uuid", asksFirst = true))
        assertEquals(Home.KeepVerified, ServerFormRules.home("", stranger, "home-uuid", asksFirst = false))
    }

    @Test
    fun `nothing found leaves the typed http address out while one is verified`() {
        assertEquals(Home.KeepVerified, ServerFormRules.home("http://192.168.1.10:8123", null, "home-uuid", asksFirst = false))
    }

    @Test
    fun `an https home address is trusted through its certificate`() {
        assertEquals(
            Home.Test("https://ha.example.com"),
            ServerFormRules.home("https://ha.example.com", null, "home-uuid", asksFirst = true),
        )
    }

    @Test
    fun `the saved token goes to a first-time instance only with consent`() {
        val consent = Consent(stranger.url, stranger.uuid)
        assertEquals(Home.NeedsConsent(consent), ServerFormRules.home("", stranger, "", asksFirst = true))
        // Not even to one that answers at the typed address.
        assertEquals(Home.NeedsConsent(consent), ServerFormRules.home(stranger.url, stranger, "", asksFirst = true))
        assertEquals(Home.Test(stranger.url), ServerFormRules.home("", stranger, "", asksFirst = true, agreed = consent))
    }

    @Test
    fun `consent covers only the instance and address it was given for`() {
        val consent = Consent(home.url, home.uuid)
        assertEquals(
            Home.NeedsConsent(Consent(stranger.url, stranger.uuid)),
            ServerFormRules.home("", stranger, "", asksFirst = true, agreed = consent),
        )
        assertEquals(
            Home.NeedsConsent(Consent(test.url, test.uuid)),
            ServerFormRules.home("", test, "", asksFirst = true, agreed = consent),
        )
        // Nor does it reach past an instance verified before.
        assertEquals(Home.KeepVerified, ServerFormRules.home("", stranger, "home-uuid", asksFirst = true, agreed = Consent(stranger.url, stranger.uuid)))
    }

    @Test
    fun `the saved token goes to an address that never worked only with consent`() {
        val typed = "http://192.168.1.250:8123"
        val alone = Consent(typed, "")
        assertEquals(Home.NeedsConsent(alone), ServerFormRules.home(typed, null, "", asksFirst = true, unconfirmed = true))
        assertEquals(Home.Test(typed), ServerFormRules.home(typed, null, "", asksFirst = true, unconfirmed = true, agreed = alone))
        // The question names the typed address, which is tested, not the one of the instance found.
        assertEquals(
            Home.NeedsConsent(Consent(typed, home.uuid)),
            ServerFormRules.home(typed, home, "", asksFirst = true, unconfirmed = true),
        )
    }

    @Test
    fun `a new token goes to a saved address that never worked only with consent too`() {
        val typed = "http://192.168.1.250:8123"
        val alone = Consent(typed, "")
        assertEquals(Home.NeedsConsent(alone), ServerFormRules.home(typed, null, "", asksFirst = false, unconfirmed = true))
        assertEquals(Home.Test(typed), ServerFormRules.home(typed, null, "", asksFirst = false, unconfirmed = true, agreed = alone))
        // Only for the address that was saved so: one typed just now is the user's own try.
        val existing = saved(typed).copy(homeUnconfirmed = true)
        assertTrue(ServerFormRules.homeUnconfirmed(existing, typed))
        assertFalse(ServerFormRules.homeUnconfirmed(existing, home.url))
        assertFalse(ServerFormRules.homeUnconfirmed(null, typed))
    }

    @Test
    fun `a port that was verified as typed is tested again, not the announced one`() {
        val proxy = "http://192.168.1.10:8080"
        assertEquals(Home.Test(proxy), ServerFormRules.home(proxy, home, "home-uuid", asksFirst = true, asTyped = true))
        assertEquals(Home.Test(home.url), ServerFormRules.home(proxy, home, "home-uuid", asksFirst = true))
    }

    @Test
    fun `a typed address the instance doesn't announce is the one tested`() {
        val typed = "http://192.168.1.250:8123"
        assertEquals(Home.Test(typed), ServerFormRules.home(typed, home, "", asksFirst = false))
    }

    @Test
    fun `a token entered now may verify a first-time instance`() {
        assertEquals(Home.Test(stranger.url), ServerFormRules.home("", stranger, "", asksFirst = false))
    }

    @Test
    fun `an unverified typed address is used as typed`() {
        assertEquals(
            Home.Test("http://192.168.1.10:8123"),
            ServerFormRules.home("http://192.168.1.10:8123", null, "", asksFirst = true),
        )
    }

    @Test
    fun `the login page of an unverified address opens only with consent`() {
        val typed = "http://192.168.1.10:8123"
        fun login(uuid: String = "", instance: HaDiscovery.Instance? = null, agreed: Consent? = null) =
            ServerFormRules.home(typed, instance, uuid, asksFirst = true, asksWithoutInstance = true, agreed = agreed)
        assertEquals(Home.NeedsConsent(Consent(typed, "")), login())
        assertEquals(Home.Test(typed), login(agreed = Consent(typed, "")))
        assertEquals(Home.Test(home.url), login(uuid = "home-uuid", instance = home))
    }

    @Test
    fun `no address and nothing found means no home`() {
        assertEquals(Home.None, ServerFormRules.home("", null, "", asksFirst = false))
    }

    // Paste detection and the clipboard

    private val header = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9."
    private val oldToken = header + "a".repeat(140)
    private val newToken = header + "b".repeat(140)

    @Test
    fun `pasting into an empty field is a paste`() {
        assertTrue(ServerFormRules.looksPasted("", newToken))
    }

    @Test
    fun `pasting over a token with the same JWT header is a paste`() {
        assertTrue(ServerFormRules.looksPasted(oldToken, newToken))
        assertEquals("b".repeat(140), ServerFormRules.insertedText(oldToken, newToken))
    }

    @Test
    fun `typing one character is not a paste`() {
        assertFalse(ServerFormRules.looksPasted(newToken.dropLast(1), newToken))
        assertFalse(ServerFormRules.looksPasted(newToken, newToken.dropLast(1)))
    }

    @Test
    fun `a short paste is not a token`() {
        assertFalse(ServerFormRules.looksPasted("", "short paste"))
    }

    @Test
    fun `the clipboard is cleared only when the field holds its content`() {
        assertTrue(ServerFormRules.clipboardHoldsPastedToken(newToken, " $newToken\n"))
        assertFalse(ServerFormRules.clipboardHoldsPastedToken(newToken, oldToken))
        assertFalse(ServerFormRules.clipboardHoldsPastedToken(newToken, ""))
        assertFalse(ServerFormRules.clipboardHoldsPastedToken(newToken, header.take(10)))
    }

    // Asking about a home address that didn't answer

    @Test
    fun `a new home address that doesn't answer is asked about before saving`() {
        fun asks(existing: ServerSettings?, home: String, tested: Boolean = true, works: Boolean = false, unconfirmed: Boolean = false) =
            ServerFormRules.asksAboutHome(existing, home, tested, works, unconfirmed)
        assertTrue(asks(null, "http://192.168.1.99:8123", unconfirmed = true))
        assertTrue(asks(saved("http://192.168.1.10:8123"), "https://typo.example.com"))
        // Saved before without ever working: still in doubt.
        assertTrue(asks(saved("http://192.168.1.99:8123"), "http://192.168.1.99:8123", unconfirmed = true))
        // Worked before: just away, or a VPN that is off.
        assertFalse(asks(saved("http://10.8.0.1:8123"), "http://10.8.0.1:8123"))
        assertFalse(asks(null, "http://192.168.1.10:8123", works = true))
        assertFalse(asks(saved(homeUuid = "home-uuid"), "", tested = false))
        assertFalse(asks(null, ""))
    }

    @Test
    fun `a new away address that doesn't answer is asked about, one saved before isn't`() {
        val existing = saved(remoteUrl = "https://ha.example.com")
        assertTrue(ServerFormRules.asksAboutRemote(null, "https://typo.example.com", works = false))
        assertTrue(ServerFormRules.asksAboutRemote(existing, "https://typo.example.com", works = false))
        assertFalse(ServerFormRules.asksAboutRemote(existing, "https://ha.example.com", works = false))
        assertFalse(ServerFormRules.asksAboutRemote(null, "https://ha.example.com", works = true))
        assertFalse(ServerFormRules.asksAboutRemote(existing, "", works = false))
    }

    // What is remembered about the home address after the test

    private val typed = "http://192.168.1.10:8123"

    private fun trust(existing: ServerSettings?, home: String = typed, instance: HaDiscovery.Instance? = null, works: Boolean) =
        ServerFormRules.homeTrust(existing, home, instance, works)

    @Test
    fun `an http home that didn't work is unconfirmed, even with an instance found`() {
        assertEquals(HomeTrust("", unconfirmed = true), trust(null, works = false))
        assertEquals(HomeTrust("", unconfirmed = true), trust(null, instance = home, works = false))
        // A public name can lead elsewhere on a stranger's network too.
        assertEquals(HomeTrust("", unconfirmed = true), trust(null, home = "http://ha.example.com", works = false))
    }

    @Test
    fun `an http home that worked is confirmed, and verified when its instance was found`() {
        assertEquals(HomeTrust("home-uuid", unconfirmed = false), trust(null, instance = home, works = true))
        assertEquals(HomeTrust("", unconfirmed = false), trust(null, works = true))
        assertEquals(HomeTrust("", unconfirmed = false), trust(saved(typed).copy(homeUnconfirmed = true), works = true))
    }

    @Test
    fun `another port that worked is remembered as the one to use`() {
        val proxy = "http://192.168.1.10:8080"
        val verified = HomeTrust("home-uuid", unconfirmed = false, asTyped = true)
        assertEquals(verified, trust(null, home = proxy, instance = home, works = true))
        val existing = saved(proxy, homeUuid = "home-uuid").copy(homeAsTyped = true)
        assertEquals(verified, trust(existing, home = proxy, instance = home, works = true))
        assertEquals(verified, trust(existing, home = proxy, works = false))
        // Another address starts over, and one verified at the announced port keeps using that.
        assertEquals(HomeTrust("home-uuid", unconfirmed = false), trust(existing, instance = home, works = true))
        assertEquals(HomeTrust("home-uuid", unconfirmed = false), trust(saved(proxy, homeUuid = "home-uuid"), home = proxy, instance = home, works = true))
    }

    @Test
    fun `an unconfirmed home stays so until it works, one that worked before keeps its state`() {
        assertEquals(HomeTrust("", unconfirmed = true), trust(saved(typed).copy(homeUnconfirmed = true), works = false))
        assertEquals(HomeTrust("", unconfirmed = false), trust(saved(typed), works = false))
        // Another address starts over.
        assertEquals(HomeTrust("", unconfirmed = true), trust(saved("http://10.8.0.1:8123"), works = false))
    }

    @Test
    fun `an address saved by a version that didn't check is unconfirmed once it doesn't answer`() {
        val old = saved(typed).copy(homeChecked = false)
        assertEquals(HomeTrust("", unconfirmed = true), trust(old, works = false))
        assertEquals(HomeTrust("", unconfirmed = false), trust(old, works = true))
    }

    @Test
    fun `an address that refuses a good token is no longer used, even if it worked before`() {
        assertEquals(
            HomeTrust("", unconfirmed = true),
            ServerFormRules.homeTrust(saved(typed), typed, null, works = false, refused = true),
        )
    }

    @Test
    fun `a verified home that doesn't answer now stays verified`() {
        assertEquals(HomeTrust("home-uuid", unconfirmed = false), trust(saved(typed, homeUuid = "home-uuid"), instance = home, works = false))
        assertEquals(HomeTrust("home-uuid", unconfirmed = false), trust(saved(typed, homeUuid = "home-uuid"), works = false))
    }

    @Test
    fun `https and empty home addresses are never unconfirmed`() {
        assertEquals(HomeTrust("", unconfirmed = false), trust(null, home = "https://ha.example.com", works = false))
        assertEquals(HomeTrust("", unconfirmed = false), trust(null, home = "", works = false))
    }
}
