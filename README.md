# SmartGarage

A connected-car control app (Jetpack Compose, Material 3) built on the **official Smartcar platform**. It reads vehicle state (battery/charge, range, odometer, location, tire pressure, fuel, lock status) and sends commands (lock/unlock, start/stop charge, set charge limit) to vehicles connected to your own Smartcar application, including the Simulator.

> Smartcar is OAuth-gated by design: the app can only reach vehicles whose owner authorized your application through Smartcar Connect.

## Status

The app talks only to a Firebase backend (Authentication, Cloud Functions in `functions/`, Firestore, Cloud Messaging) that holds the Smartcar client secret; it never calls Smartcar directly. What is still open is listed at the top of [Firebase_Integration.md](Firebase_Integration.md).

## Build

1. Put `google-services.json` (Firebase console, project settings, Android app `com.smartgarage.android`) in `app/`. It is gitignored.
2. In `local.properties` (gitignored) set `sdk.dir`, and `MAPS_API_KEY` for the map.

```bash
./gradlew :app:assembleDebug          # APK at app/build/outputs/apk/debug/
```

## Backend

```bash
cd functions && npm install
npm test && npm run e2e               # needs Java 21 for the emulators
cd .. && firebase deploy --only functions
```

To connect cars, put the Smartcar ids in `functions/.env`, set the secrets, then deploy again:

```bash
firebase functions:secrets:set SMARTCAR_CLIENT_SECRET
firebase functions:secrets:set SMARTCAR_MANAGEMENT_TOKEN
```

## Responsive design

The UI adapts via `WindowSizeClass`: bottom bar (compact), navigation rail (medium), rail plus a two-pane garage list/detail (expanded).

## Security

The Smartcar client secret must live only on the server. Never put it in the app.
