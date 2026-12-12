# Firebase Cloud Messaging (FCM) Setup for ResQ

Firebase Cloud Messaging is used **exclusively** for real-time push notifications (`Nearby Emergency Alerts` and `SOS Assistance Updates`). Authentication, database storage, routing, and emergency records stay on the ResQ FastAPI + SQLite backend.

## Security Rules
- **Never commit** `app/google-services.json` or any `*-firebase-adminsdk-*.json` file to Git (both are ignored in `.gitignore`).
- **Never bundle** the Firebase Admin private key inside the Android APK.

## 1. Android App Configuration
1. Open the [Firebase Console](https://console.firebase.google.com/) and create or select a project.
2. Add an Android app with package name `com.resq.emergency`.
3. Download **`google-services.json`** and copy it to:
   `app/google-services.json`
4. Rebuild the Android APK (`app/build.gradle.kts` automatically applies `com.google.gms.google-services` whenever `app/google-services.json` is present).

## 2. Backend Server Configuration
1. In Firebase Console -> **Project settings -> Service accounts**, click **Generate new private key**.
2. Save the downloaded JSON file safely outside the APK (for example: `backend/secrets/firebase-adminsdk.json`).
3. Set the path in `backend/.env` or your environment before running the FastAPI server:
   ```env
   RESQ_FIREBASE_CREDENTIALS_PATH=secrets/firebase-adminsdk.json
   ```
   *(Or set standard `GOOGLE_APPLICATION_CREDENTIALS`.)*
4. Optional configurable thresholds (`backend/.env` with `RESQ_` prefix):
   - `RESQ_NEARBY_RADIUS_KM=2.0` (default proximity radius in km)
   - `RESQ_NEARBY_LOCATION_FRESHNESS_S=300` (default 5-minute freshness window)
   - `RESQ_NEARBY_MAX_ACCURACY_M=500`
   - `RESQ_NEARBY_MAX_NOTIFICATIONS_PER_SOS=15`
   - `RESQ_NEARBY_MAX_RESPONDERS_PER_SOS=5`

## 3. Verifying Delivery
- Android devices require active internet access and Google Play Services to receive FCM messages.
- In the ResQ Admin Dashboard under **Community Emergency Response**, check `Push service: Firebase Admin configured`.
- On both test devices, enable **Profile -> Community Assistance -> Enable Nearby Emergency Alerts**, grant notification + location permissions, and verify `Push alerts service: Ready`.

