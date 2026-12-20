# RadarNav for Android and Android Auto

A personal, sideloaded Android app.

- **Phone:** shows the RadarNav web app (https://deathtone214.github.io/radarnav/), with GPS and read-aloud working through Android.
- **Car (Android Auto):** a native navigation screen with the OpenStreetMap map, NEXRAD radar overlay (Radar on/off), destination search (Photon type-ahead, Nominatim on search), OSRM turn-by-turn with spoken prompts and rerouting, and National Weather Service alerts here and along the route, read aloud.

## Install so Android Auto shows it
Android Auto only lists Car App Library apps (like this one) that it believes came from Google Play. Its "Unknown sources" developer setting does **not** cover them, so installing the APK from a browser works on the phone but the app never appears in the car.

Two ways that work:

**A. From a computer over USB (free)**
1. On the phone: Settings → About phone → tap **Build number** 7 times, then Settings → System → Developer options → turn on **USB debugging**.
2. On the computer, install Android platform-tools (adb) and download RadarNav.apk from https://github.com/Deathtone214/radarnav/releases/download/android-latest/RadarNav.apk
3. Plug the phone in, accept the "Allow USB debugging" prompt, then run:
   `adb install -r -i com.android.vending RadarNav.apk`
4. Open RadarNav on the phone once and allow location. Connect to the car.

Install each new build the same way (installing it from the browser would hide it from Android Auto again).

**B. Google Play internal testing ($25 Play developer account)**
Upload the app to an internal testing track in Play Console and install it from the Play Store link. No public review; updates come through Play.

## Build
GitHub Actions (`.github/workflows/android.yml`) builds `RadarNav.apk` on every push that touches `android/` and publishes it to the `android-latest` release.
