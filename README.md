# ResQ
Your emergency companion for safer navigation, disaster assistance, and emergency coordination.

**Stack:** Kotlin, Jetpack Compose, MVVM, Coroutines/Flow, Navigation Compose, Gradle Kotlin DSL, version catalog.

## Setup and build
1. Install Android Studio with JDK 17+ and Android SDK Platform 35.
2. Open this folder. Studio creates `local.properties`.
3. The wrapper scripts and JAR are not included. With Gradle 8.9 installed, run `gradle wrapper --gradle-version 8.9`.
4. Build with an HTTPS API endpoint: `./gradlew assembleDebug -PresqBaseUrl=https://<API_HOST>/` (Windows: `gradlew.bat assembleDebug -PresqBaseUrl=https://<API_HOST>/`). The app has no insecure HTTP default and rejects non-HTTPS API URLs.

## Status
Source written: screens, navigation, themes, login, registration, shelter list, crisis map, shelter routing. **The Android app has not yet been compiled or run.** SOS, hazard reporting, notifications and the assistant are unimplemented.

Backend foundation is implemented and tested: see `backend/README.md`.

## Accounts, backend and demo data
1. Set up and start the backend (`backend/README.md`, which also covers demo data). Use demo data only on a development machine.
2. Expose the backend through a trusted HTTPS endpoint. For local development, terminate TLS with a certificate trusted by the device; do not point the app directly at the backend's plain-HTTP development server.
3. In the app, choose "Create an account", then log in.

## Shelter routing
1. In `backend/`, install requirements, then build the demo road graph: `python -m app.routing.import_graph --bbox WEST SOUTH EAST NORTH` (details and the offline option are in `backend/README.md`).
2. To store it elsewhere, set `RESQ_GRAPH_PATH` in `backend/.env`.
3. Start the backend. Add a shelter **inside the imported area**, mark it open and give it available beds (admin API, see the interactive docs at `/docs`). The `seed-demo` shelters sit at 0,0 and are unreachable.
4. In the app, open Map, tap "Find nearest safe shelter", optionally enter the number of people, and allow precise location.
5. **On a phone:** follow "Connecting an Android phone" in `backend/README.md` for network setup, then build with `-PresqBaseUrl=https://<TRUSTED_HTTPS_API_HOST>/`. You must be physically inside the imported area, or set a mock location (in the emulator: Extended controls > Location).

API example:
```
curl -X POST http://127.0.0.1:8000/api/v1/routes/nearest-shelter -H "Content-Type: application/json" -d '{"latitude": 16.51, "longitude": 80.63, "headcount": 2}'
```

**Route guidance is not a safety guarantee.** It uses OpenStreetMap roads and only the confirmed hazards ResQ has; at present no hazard source is connected. A road on the route may be flooded or damaged. Follow local authorities, never enter floodwater, and call 112 (India) in an emergency.

## Crisis map
- **Technology:** MapLibre Native for Android 11.13.5 (pinned to match Kotlin 2.0; newer majors need a Kotlin upgrade).
- **Tiles:** OpenFreeMap style `https://tiles.openfreemap.org/styles/liberty`, OpenStreetMap data. Override with `-PresqMapStyleUrl=<style URL>`; an empty value shows "map unavailable".
- **Limits:** the public instance is free with no key or request limit, but has no uptime guarantee or warranty (https://openfreemap.org/tos/). Keep the on-map attribution. No bulk or offline tile download is done.
- **Location:** foreground only, one fix when you tap "My location", via Android's `LocationManager`. Not saved or logged. It is sent to the ResQ server only when you request a shelter route (a separate fix, requiring precise location). The tile provider does receive requests for the areas you view. The map works if permission is denied.
- **Shelter markers:** from `GET /api/v1/shelters`. The last download is saved on the phone and labelled as possibly outdated when shown. Saved shelter data does not make the map tiles available offline.
