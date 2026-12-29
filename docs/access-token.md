# Your access token

Back to the [README](../README.md)

The widget logs in to Home Assistant with a long-lived access token: one the app gets when you sign in, or one you paste. This is what the app does with it; the file names point into `app/src/main/java/io/github/kopecmi8/hasstiles/`, so you can check.

- **Created without your password:** when you tap **Sign in with Home Assistant**, the login page of your own Home Assistant opens in the browser (`ui/SignInActivity.kt`). It gives the app a one-time code, which the app exchanges for a token named "Hass Tiles" with your phone's model and the time (`ha/HaSignIn.kt`). The token can do whatever the user you signed in as can. It is deleted from Home Assistant when you sign in again as the same user, but not when you uninstall the app: then delete it in your profile.
- **Stored encrypted** with an AES-GCM key that never leaves the Android Keystore of your phone (`data/TokenCipher.kt`). It is left out of Android backups and transfers to a new phone, and uninstalling the app deletes it.
- **Sent only to your Home Assistant:** in the `Authorization` header of REST calls and in the WebSocket login message, to the addresses you entered. That is the away address, and the home address when it is `https://` or when the Home Assistant found at setup, recognized by its instance ID over mDNS, answers there (`ha/HaEndpoint.kt`). Redirects to another address (host, port, or between `http` and `https`) are not followed; the app tells you where they lead instead.
- **Entered carefully:** while the form with the token is open, Android keeps the screen out of screenshots, screen recordings and the recent-apps preview. A pasted token is removed from the clipboard right away (your keyboard's own clipboard history may still keep a copy). What you type stays in memory only. The saved token is reused only with the addresses it was saved with: change an address and it asks for the token again. When the app finds your Home Assistant on a network for the first time, or the home address has never worked yet, it asks whether you are at home before it sends the saved token there. A new token is asked about too when the home address has never worked yet. It asks the same before it opens the login page at a local http address where it hasn't verified your Home Assistant.
- **The address on the login page:** Home Assistant says there that `https://hasstiles.app/android/` gets access. That is how it knows Hass Tiles. Your Home Assistant reads that page during the login, to learn that it may return to the app, so it needs internet access then. The page itself gets neither your password nor your token ([its source](android/index.html)).
- **Never logged and never sent anywhere else.** The app has no analytics, no crash reporting and no servers of its own. See the [privacy policy](../PRIVACY.md).

## Use a separate user without admin rights

This matters more than anything the app can do: a token can do whatever its user can. In Home Assistant, go to **Settings** → **People**, add a person who can log in and leave **Administrator** and **Local access only** off (with the latter on, the token is refused away from home). Then sign in to Hass Tiles as that user, or create the token in its profile. Everything Hass Tiles uses works without admin rights. Such a user still sees and controls all your entities (Home Assistant has no per-entity permissions), but can't change the configuration, integrations, users or add-ons. Deleting the token in the profile's **Security** tab cuts the widget off at once.

## When the token is refused, and other cases

- If the widget works at home but says the token is invalid when you're out, check the token's user in Home Assistant (**Settings** → **People**): with **Local access only** on, Home Assistant refuses its token from outside your home network. Turn it off, then tap **Try again** in the app.
- Over a plain `http://` home address the token travels unencrypted on your home network, as it does for any Home Assistant client. Use an `https://` home address if you don't trust everyone on that network.
- An `http://` home address that didn't answer when you saved it (you were away, say) isn't used until you save the settings again where it works. Otherwise the token could go to another device with the same address on a stranger's Wi-Fi. Until then the app uses the away address. A typed IP address is always tried as typed, even when the app finds a Home Assistant elsewhere on the network.
- If you typed an `http://` home address that works and the app didn't find your Home Assistant there over mDNS when you saved it (a VPN address, zeroconf turned off), it uses that address as you typed it, on whatever network the phone is on. The app warns about this when you save and in its settings.

To check that a downloaded APK is the real one, or to report a security problem, see [SECURITY.md](../SECURITY.md).
