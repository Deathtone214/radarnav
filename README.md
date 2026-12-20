# RadarNav

Mobile map navigation with live weather radar — a single-page web app prototype (future Android app).

**Live app:** open the GitHub Pages link for this repository on your phone, allow location access, then use Share → Add to Home Screen.

## Features
- Live NEXRAD weather radar (US, via Iowa Environmental Mesonet) with a 50-minute loop; RainViewer radar outside the US
- National Weather Service alerts for your location and along your route, read aloud
- Radio panel (📻): live internet radio stations by category and state (Radio Browser), plus a Zello tab to listen to channels with your own login, and a Broadcastify scanner-feeds link
- Address suggestions while typing (Photon, with Nominatim as backup), full address search on Enter (Nominatim), driving routes and turn-by-turn directions (OSRM)
- Voice guidance, automatic rerouting, arrival detection, ✕ button to cancel a route or active navigation
- Zoom buttons, day / night / auto (sunset) themes
- Traffic layer (TomTom) built in but switched off for now (`FEATURES.traffic`)

## Files
- `index.html` — the whole app
- `geo.json`, `places.json` — only used by the offline preview mode (when map services are blocked)

## Notes
Uses free public services meant for personal use. Needs https (GitHub Pages provides it) for GPS.
