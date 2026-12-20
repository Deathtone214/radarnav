# RadarNav for Android and Android Auto

A personal, sideloaded Android app.

- **Phone:** shows the RadarNav web app (https://deathtone214.github.io/radarnav/), with GPS and read-aloud working through Android.
- **Car (Android Auto):** a native navigation screen with the OpenStreetMap map, NEXRAD radar overlay (Radar on/off), destination search (Photon type-ahead, Nominatim on search), OSRM turn-by-turn with spoken prompts and rerouting, and National Weather Service alerts here and along the route, read aloud.

## Install on your phone
1. On the phone, open https://github.com/Deathtone214/radarnav/releases/download/android-latest/RadarNav.apk
2. Open the downloaded file. If asked, allow your browser to install unknown apps. If Play Protect warns, tap **More details → Install anyway**.
3. Open RadarNav once and allow location (and notifications).

New builds install over the old one the same way.

## Turn it on in Android Auto
1. Phone **Settings → Connected devices → Connection preferences → Android Auto** (or search Settings for "Android Auto").
2. Scroll to the bottom and tap **Version** about 10 times, then confirm to turn on developer mode.
3. Tap the **⋮** menu at the top right → **Developer settings** → check **Unknown sources**.
4. Connect to the car. RadarNav appears in the Android Auto app list (if not, use **Customize launcher** in Android Auto settings).

## Build
GitHub Actions (`.github/workflows/android.yml`) builds `RadarNav.apk` on every push that touches `android/` and publishes it to the `android-latest` release.
