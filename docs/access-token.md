# Your access token

Back to the [README](../README.md)

The widget logs in to Home Assistant with your long-lived access token. This is what the app does with it; the file names point into `app/src/main/java/io/github/kopecmi8/hasstiles/`, so you can check.

- **Stored encrypted** with an AES-GCM key that never leaves the Android Keystore of your phone (`data/TokenCipher.kt`). It is left out of Android backups and transfers to a new phone, and uninstalling the app deletes it.
- **Sent only to your Home Assistant:** in the `Authorization` header of REST calls and in the WebSocket login message, to the addresses you entered. That is the away address, and the home address when it is `https://` or when the Home Assistant found at setup, recognized by its instance ID over mDNS, answers there (`ha/HaEndpoint.kt`). Redirects to another address (host, port, or between `http` and `https`) are not followed; the app tells you where they lead instead.
- **Entered carefully:** while the form with the token is open, Android keeps the screen out of screenshots, screen recordings and the recent-apps preview. A pasted token is removed from the clipboard right away (your keyboard's own clipboard history may still keep a copy). What you type stays in memory only. The saved token is reused only with the addresses it was saved with: change an address and it asks for the token again. When the app finds your Home Assistant on a network for the first time, or the home address has never worked yet, it asks whether you are at home before it sends the saved token there. A new token is asked about too when the home address has never worked yet.
- **Never logged and never sent anywhere else.** The app has no analytics, no crash reporting and no servers of its own. See the [privacy policy](../PRIVACY.md).

## Use a separate user without admin rights

This matters more than anything the app can do: a token can do whatever its user can. In Home Assistant, go to **Settings** → **People**, add a person who can log in and leave **Administrator** and **Local access only** off (with the latter on, the token is refused away from home). Log in as that user and create the token in its profile. Everything Hass Tiles uses works without admin rights. Such a user still sees and controls all your entities (Home Assistant has no per-entity permissions), but can't change the configuration, integrations, users or add-ons. Deleting the token in the profile's **Security** tab cuts the widget off at once.

## When the token is refused, and other cases

- If the widget works at home but says the token is invalid when you're out, check the token's user in Home Assistant (**Settings** → **People**): with **Local access only** on, Home Assistant refuses its token from outside your home network. Turn it off, then tap **Try again** in the app.
- Over a plain `http://` home address the token travels unencrypted on your home network, as it does for any Home Assistant client. Use an `https://` home address if you don't trust everyone on that network.
- An `http://` home address that didn't answer when you saved it (you were away, say) isn't used until you save the settings again where it works. Otherwise the token could go to another device with the same address on a stranger's Wi-Fi. Until then the app uses the away address. A typed IP address is always tried as typed, even when the app finds a Home Assistant elsewhere on the network.
- If you typed an `http://` home address that works and the app didn't find your Home Assistant there over mDNS when you saved it (a VPN address, zeroconf turned off), it uses that address as you typed it, on whatever network the phone is on. The app warns about this when you save and in its settings.

To check that a downloaded APK is the real one, or to report a security problem, see [SECURITY.md](../SECURITY.md).
