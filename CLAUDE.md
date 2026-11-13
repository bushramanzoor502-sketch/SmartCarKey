# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

SmartGarage: a connected-car app built on the official Smartcar platform. Two independent Gradle projects (no root build):

- `backend/` — Kotlin + Ktor (Netty) server. Holds the Smartcar client secret, obtains an **application token** (`client_credentials`), and proxies the Smartcar Vehicle API **v3**.
- `android/` — Jetpack Compose (Material 3) app that talks **only** to the backend, never to Smartcar directly.

The client secret must stay in `backend/.env` (gitignored; template in `backend/.env.example`). Never move it into the Android app.

## Toolchain (this machine)

There is no system Gradle and the PATH Java is 20, so set JDK 21 before running either wrapper:

```bash
export JAVA_HOME="C:/Users/hp/.gradle/jdks/eclipse_adoptium-21-amd64-windows.2"
```

Android SDK: `C:\Users\hp\AppData\Local\Android\Sdk` (adb in `platform-tools/`).

## Commands

Backend (run from `backend/`):

```bash
./gradlew build                 # compile + jar
./gradlew run --no-daemon       # start server on :8080 (needs SMARTCAR_CLIENT_ID/SECRET in .env)
curl localhost:8080/health      # no credentials needed
```

`build/libs/*.jar` is **not** a fat jar, so start the server with `./gradlew run` or `./gradlew installDist` + `build/install/smartgarage-backend/bin/smartgarage-backend` (what `backend/Dockerfile` does), never `java -jar`. `main()` exits early with a `[startup error]` message when credentials are missing, or when `SC_VEHICLE_MODE` is not `simulated` and `APP_API_KEY` is unset.

Deployment: Render Blueprint `render.yaml` (repo root) builds `backend/Dockerfile`; secrets are set in the Render dashboard (`sync: false`). Docker is not installed on this machine, so verify locally with `installDist` instead.

Android (run from `android/`):

```bash
./gradlew :app:assembleDebug    # APK -> app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb reverse tcp:8080 tcp:8080   # physical device over USB: phone's localhost:8080 -> PC backend
```

There are no test source sets or lint configs yet.

## Configuration

- `backend/.env`: `SMARTCAR_CLIENT_ID`, `SMARTCAR_CLIENT_SECRET`, `PORT` (8080), `SC_UNIT_SYSTEM` (`metric|imperial`), `SC_VEHICLE_MODE` (`simulated|live|all`, default `simulated`), `APP_API_KEY` (required unless simulated; checked as the `X-App-Key` header on every `/api` route, `/health` stays open). `Config.kt` reads env vars first, then `.env`.
- `android/local.properties` → BuildConfig: `BACKEND_BASE_URL` (emulator `http://10.0.2.2:8080`), optional `SMARTCAR_CLIENT_ID` / `SMARTCAR_REDIRECT_URI` (enables in-app Smartcar Connect), `APP_API_KEY` (sent by `BackendApi` via `defaultRequest`), `SMARTCAR_MODE` (`live` default / `simulated`, picks the Connect mode). Cleartext HTTP is allowed only in debug builds (`usesCleartext` manifest placeholder).
- The backend URL can also be changed at runtime in the app's Settings tab (persisted in DataStore, overrides BuildConfig). On a USB-connected physical device use `http://localhost:8080` with `adb reverse`.

## Architecture

### Backend (`backend/src/main/kotlin/com/smartgarage/`)

- `smartcar/SmartcarClient.kt` is the **single place** for all Smartcar HTTP calls and v3 response shapes — fix API-shape issues there.
  - `/v3/connections` hides simulated vehicles unless `filter[vehicle.mode]=simulated` is passed; the mode comes from `SC_VEHICLE_MODE`.
  - Each connection gives a `vehicleId` and a `userId`. Signal reads and commands need the `sc-user-id` header, so the client caches vehicleId → summary (`resolveVehicle`).
  - Vehicle state comes from one `GET /vehicles/{id}/signals`, mapped by signal code (e.g. `tractionbattery-stateofcharge`, `closure-islocked`, `charge-chargelimits`).
  - Commands return 200 (done) or 202 (the client polls `command-executions/{id}` until it is no longer pending).
- `smartcar/TokenManager.kt` — caches the app token behind a Mutex and refreshes it about 60s before its 1h expiry. The token has no refresh token; it simply re-requests one.
- `smartcar/SmartcarModels.kt` holds the Smartcar wire DTOs. `ApiModels.kt` holds the app-facing DTOs (`VehicleSummary`, `VehicleState`, `CommandResult`, …), which **must stay in sync with `android/.../data/remote/Dto.kt`**.
- `Application.kt` installs StatusPages, which maps `SmartcarException` to clean `ErrorResponse` JSON (4xx passed through, everything else → 502). Routes live in `routes/VehicleRoutes.kt` and `routes/CommandRoutes.kt` under `/api/vehicles`.
- Ktor 2.3.x quirk: the CallLogging package is spelled `io.ktor.server.plugins.callloging`.

### Android (`android/app/src/main/java/com/smartgarage/android/`)

- Manual DI (no Hilt): `SmartGarageApp` builds an `AppContainer` (BackendApi, VehicleRepository, SettingsStore) and keeps the backend URL synced from settings. ViewModels get it through `CreationExtras.appContainer` (`ui/ContainerProvider.kt`).
- Data layer: `data/remote/BackendApi.kt` (Ktor client, OkHttp engine) → `data/VehicleRepository.kt`. Errors surface as `BackendException`.
- Adaptive UI: `MainActivity` computes a `WindowSizeClass`, and `ui/navigation/AppScaffold.kt` switches between a bottom bar (compact), a navigation rail (medium), and a rail with a two-pane garage list/detail (expanded). Keep new screens working in all three layouts.
- Screens: `ui/garage`, `ui/vehicle` (signals + commands), `ui/connect` (Smartcar Connect via `smartcar-auth` 4.4.0, mode from `BuildConfig.SMARTCAR_MODE`), `ui/settings`. Shared composables are in `ui/components/UiComponents.kt`.
- smartcar-auth 4.4.0 notes: `SmartcarCallback.handleResponse` takes a **nullable** `SmartcarResponse?` (null means cancelled). The SDK handles the OAuth redirect internally, so there is no app-side intent-filter.

## Testing against the Smartcar Simulator

Simulated vehicles in the Smartcar Dashboard are connected to the app automatically. Start the backend, open the app, and the car shows up in Garage. To check that reads work, change a signal in the Dashboard's Vehicle state tab, publish it, and refresh the app.
