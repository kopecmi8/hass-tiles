# Changelog

## v0.1.0

First release.

- Widgets with any number of Home Assistant entities, as tiles or compact chips, styled after Mushroom cards.
- Live updates over the WebSocket API while the screen is on; refresh every 15 minutes otherwise.
- Tap to toggle lights, switches and fans, run scenes and scripts, press buttons.
- Tiles size themselves to the widget; tall ones switch to a big-icon layout.
- Entities that are on get a tile tinted in their color.
- Home and away address with automatic switching; the home address defaults to `homeassistant.local`.
- Own names and `mdi:` icons per entity; Material You colors, light and dark mode; English and Czech.
