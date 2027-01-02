# Privacy policy

*Hass Tiles, Android app `io.github.kopecmi8.hasstiles`. Last updated: 2027-01-02.*

Hass Tiles shows home-screen widgets for your own [Home Assistant](https://www.home-assistant.io/) server. It is developed by Michal Kopecký as an open-source hobby project; the source code is at <https://github.com/kopecmi8/hass-tiles>.

## The short version

The app talks only to your own Home Assistant. The developer receives no data from it: there are no analytics, no crash reporting, no ads, no accounts and no servers of the developer's.

## What the app stores on your phone

- **Your Home Assistant addresses and long-lived access token** (created when you sign in, or pasted). The token is stored encrypted, with a key kept in the Android Keystore of your device.
- **Your widget setup:** which entities each widget shows, their names, icons and order.
- **The last known states** of those entities, so widgets can show something before they reconnect.

Nothing is included in Android backups or moved to a new phone. Uninstalling the app deletes all of it.

**Save a backup** writes your widget setup, without the addresses and the token, to a file in the place you pick. The app doesn't keep track of the file: it stays there until you delete it, and if you pick a cloud storage, its provider has it.

## What the app sends, and where

- **To your Home Assistant only:** the access token (to log in), requests for the states of the entities on your widgets, and the commands you give by tapping (toggle a light, set a temperature, ...). These go to the home and away addresses you entered. A plain-`http` home address is used only on the network where the app found your Home Assistant at setup.
- **On your local network:** to find your Home Assistant, the app listens for its mDNS (zeroconf) announcement. No token or personal data is sent for that.
- **When you tap Report a problem:** the app opens a form on GitHub in your browser, with the versions of the app, Home Assistant and Android and your phone's model filled in by the link. It is published only if you post it there, and you can change it first.
- **In the demo** (**Try it without Home Assistant**): nothing. The demo's home is inside the app.
- **Nothing else.** The app contacts no other server. When you sign in, your Home Assistant itself (not the app) loads the page <https://hasstiles.app/android/>, hosted on GitHub Pages, to check where it may return to; nothing about you is in that request except your Home Assistant's IP address.

What happens to data inside your Home Assistant (for example its history and logs) is governed by your Home Assistant setup, not by this app.

## Permissions

- **Internet and network state:** to connect to your Home Assistant and to notice when you change networks.
- **Foreground service:** to keep a live connection open while the screen is on, so widgets update at once. While it runs, Android lists it under Active apps in Quick Settings (on Android 12 and older, as a notification). You can turn live updates off in the app.
- **Run at startup:** to restart live updates after a reboot or an app update, if you have a widget on your home screen.
- **Visibility of the Home Assistant app:** so the control sheet can open an entity in the official Home Assistant app.

## Children

The app is not directed at children.

## Changes and contact

Changes to this policy are published in this file; its history is on GitHub. Questions: open an issue at <https://github.com/kopecmi8/hass-tiles/issues>.

---

# Zásady ochrany osobních údajů (česky)

*Hass Tiles, aplikace pro Android `io.github.kopecmi8.hasstiles`. Poslední změna: 2. 1. 2027.*

Hass Tiles zobrazuje widgety na ploše pro váš vlastní server [Home Assistant](https://www.home-assistant.io/). Vyvíjí ji Michal Kopecký jako open-source hobby projekt; zdrojový kód je na <https://github.com/kopecmi8/hass-tiles>.

**Stručně:** aplikace komunikuje jen s vaším Home Assistantem. Vývojář z ní nedostává žádná data: žádná analytika, hlášení pádů, reklamy, účty ani servery vývojáře.

- **V telefonu** se ukládají adresy vašeho Home Assistantu a přístupový token (šifrovaný klíčem z Android Keystore), nastavení widgetů a poslední známé stavy entit. Nic z toho se nezálohuje ani nepřenáší do nového telefonu; odinstalace vše smaže.
- **Odesílá se jen do vašeho Home Assistantu:** token pro přihlášení, dotazy na stavy entit z widgetů a vaše povely (rozsvítit, nastavit teplotu, ...), na domácí a vzdálenou adresu, které jste zadali. Domácí adresa přes nešifrované `http` se použije jen v síti, kde aplikace váš Home Assistant při nastavení našla.
- **V místní síti** aplikace hledá Home Assistant podle jeho mDNS oznámení; přitom neposílá token ani osobní údaje.
- **Když klepnete na Nahlásit problém,** aplikace otevře v prohlížeči formulář na GitHubu a odkazem v něm předvyplní verze aplikace, Home Assistantu a Androidu a model telefonu. Zveřejní se, jen když formulář odešlete, a předtím je můžete změnit.
- **V ukázce** (**Vyzkoušet bez Home Assistantu**) se neodesílá nic, její domácnost je přímo v aplikaci.
- **Nikam jinam** aplikace nic neposílá. Při přihlášení si váš Home Assistant (ne aplikace) načte stránku <https://hasstiles.app/android/>, kterou hostují GitHub Pages, aby ověřil, kam se smí vrátit; GitHub přitom uvidí jen jeho IP adresu.
- **Oprávnění:** internet a stav sítě (spojení s Home Assistantem), služba na popředí (živé aktualizace při zapnutém displeji; Android ji ukazuje mezi aktivními aplikacemi, lze vypnout), spuštění po startu (obnovení živých aktualizací), viditelnost aplikace Home Assistant (otevření entity v ní).

Aplikace není určena dětem. Dotazy: <https://github.com/kopecmi8/hass-tiles/issues>.
