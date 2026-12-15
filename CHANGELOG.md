# Changelog

## v0.1.1

**After updating:** open the app and save the server settings once while you're at home, so it can find your Home Assistant on the network. Until then, the default `homeassistant.local` isn't tried and the widget connects through the away address; a home address you typed in yourself works as before.

- Security: the token is sent to a plain-http home address only when the Home Assistant instance found at setup (by its mDNS uuid) is on the current network, at the address it announces. On foreign Wi-Fi and mobile data the home address is no longer tried, and `homeassistant.local` is never tried blind.
- Security: the away address defaults to `https://`, the form warns about `http://`, and https addresses are never followed to http.
- Tiles fill the widget's whole height, with no empty strip below a few tiles.
- Low tiles (a title above, two rows in a small widget) get a smaller icon and tighter padding, so the state under the name is no longer cut off.
- Chips show the name for things you switch (the tint says whether they're on) and the reading for sensors, and wrap onto up to three lines instead of squeezing into one.
- Reorder a widget's entities by dragging: grab the handle, or hold a row. The arrow buttons are gone, which leaves names more room; TalkBack offers move up / down as actions.
- Entity search: things you control (lights, switches, covers, scenes, ...) come first, config and diagnostic entities last; words match in any order; entities already on the widget are shown with a check mark (tap to remove); results stay above the keyboard; a message when nothing matches.

## v0.1.0

First release.

- Widgets with any number of Home Assistant entities, as tiles or compact chips, styled after Mushroom cards.
- Live updates over the WebSocket API while the screen is on; refresh every 15 minutes otherwise.
- Tap to toggle lights, switches and fans, run scenes and scripts, press buttons.
- Tiles size themselves to the widget; tall ones switch to a big-icon layout.
- Entities that are on get a tile tinted in their color.
- Home and away address with automatic switching; the home address defaults to `homeassistant.local`.
- Own names and `mdi:` icons per entity; Material You colors, light and dark mode; English and Czech.
