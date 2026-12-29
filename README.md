# SmartGarage

A connected-car control app (Jetpack Compose, Material 3) built on the **official Smartcar platform**. It reads vehicle state (battery/charge, range, odometer, location, tire pressure, fuel, lock status) and sends commands (lock/unlock, start/stop charge, set charge limit) to vehicles connected to your own Smartcar application, including the Simulator.

> Smartcar is OAuth-gated by design: the app can only reach vehicles whose owner authorized your application through Smartcar Connect.

## Status

The app talks only to a backend that holds the Smartcar client secret; it never calls Smartcar directly. The previous Ktor backend was removed from this repo on 2026-12-29 (archived outside the repo). Its replacement is planned in [Firebase_Integration.md](Firebase_Integration.md). Until a backend is running, sign-in and commands will not work.

## Build

Edit `local.properties` (gitignored):

```
sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
BACKEND_BASE_URL=https://<your-backend>
# Optional — enables in-app Smartcar Connect:
# SMARTCAR_CLIENT_ID=...
# SMARTCAR_REDIRECT_URI=sc<clientId>://oauth
# APP_API_KEY=...
# SMARTCAR_MODE=live        # or "simulated"
```

```bash
./gradlew :app:assembleDebug          # APK at app/build/outputs/apk/debug/
```

Only **debug** builds allow plain HTTP. The backend URL can also be changed at runtime in the app's **Settings** tab.

## Responsive design

The UI adapts via `WindowSizeClass`: bottom bar (compact), navigation rail (medium), rail plus a two-pane garage list/detail (expanded).

## Security

The Smartcar client secret must live only on the server. Never put it in the app.
