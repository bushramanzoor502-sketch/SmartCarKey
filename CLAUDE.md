# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

SmartGarage: a connected-car app built on the official Smartcar platform. The repo root **is** the Android Gradle project (`app/`, `settings.gradle.kts`, `gradlew`); the backend is a separate Gradle project in `backend/`.

- `backend/` — Kotlin + Ktor (Netty) server. Holds the Smartcar client secret, obtains an **application token** (`client_credentials`), and proxies the Smartcar Vehicle API **v3**.
- root (`app/`) — Jetpack Compose (Material 3) app that talks **only** to the backend, never to Smartcar directly.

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

`build/libs/*.jar` is **not** a fat jar, so start the server with `./gradlew run` or `./gradlew installDist` + `build/install/smartgarage-backend/bin/smartgarage-backend` (what `backend/Dockerfile` does), never `java -jar`. `main()` exits early with a `[startup error]` message when credentials are missing, when `JWT_SECRET` is under 32 bytes, or when `SC_VEHICLE_MODE` is not `simulated` and `APP_API_KEY` is unset.

Backend tests: `./gradlew test` (`GarageFlowTest` and `SmartcarV3Test`, run against a fake Smartcar built on Ktor MockEngine). If the Kotlin daemon won't connect on this PC, add `-Pkotlin.compiler.execution.strategy=in-process`.

Deployment: Render Blueprint `render.yaml` (repo root) builds `backend/Dockerfile`; secrets are set in the Render dashboard (`sync: false`). Docker is not installed on this machine, so verify locally with `installDist` instead.

Android (run from the repo root):

```bash
./gradlew :app:assembleDebug    # APK -> app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb reverse tcp:8080 tcp:8080   # physical device over USB: phone's localhost:8080 -> PC backend
```

The Android app has no test source sets or lint configs yet.

## Configuration

- `backend/.env`: `Config.kt` reads env vars first, then `.env`. Keys:
  - Smartcar credentials: `SMARTCAR_CLIENT_ID`, `SMARTCAR_CLIENT_SECRET`.
  - `PORT` (8080), `SC_UNIT_SYSTEM` (`metric|imperial`), `SC_VEHICLE_MODE` (`simulated|live|all`).
  - `APP_API_KEY`: required unless the mode is simulated. It is checked as the `X-App-Key` header on every `/api` route; `/health` and `/webhooks` stay open.
  - `JWT_SECRET` (required, at least 32 bytes).
  - Database: `DATABASE_URL` (Postgres, e.g. Neon; pasted as `postgresql://user:pass@host/db?sslmode=require` or a `jdbc:` URL). When unset, an H2 file at `DB_PATH` is used.
  - `RESEND_API_KEY` + `EMAIL_FROM` (optional): password-reset emails. Without them `/api/auth/password/*` returns 501 and the app says reset isn't available.
  - Connect: `SMARTCAR_REDIRECT_URI` (default `sc<clientId>://oauth`) and `SMARTCAR_MODE` (`live|simulated`).
  - `SMARTCAR_MANAGEMENT_TOKEN` (optional): verifies webhook signatures.
- `local.properties` (root) → BuildConfig: `BACKEND_BASE_URL` (emulator `http://10.0.2.2:8080`), optional `SMARTCAR_CLIENT_ID` / `SMARTCAR_REDIRECT_URI` (enables in-app Smartcar Connect), `APP_API_KEY` (sent by `BackendApi` via `defaultRequest`), `SMARTCAR_MODE` (`live` default / `simulated`, picks the Connect mode). Cleartext HTTP is allowed only in debug builds (`usesCleartext` manifest placeholder).
- The backend URL can also be changed at runtime in the app's Settings tab (persisted in DataStore, overrides BuildConfig). On a USB-connected physical device use `http://localhost:8080` with `adb reverse`.

## Architecture

### Backend (`backend/src/main/kotlin/com/smartgarage/`)

- `smartcar/SmartcarV3.kt` is the **single place** for all Smartcar HTTP calls (official Vehicle API v3).
  - Token: the app token is cached and renewed 60 s before its 1 h expiry, plus one retry after a 401.
  - Endpoints: paginated `/connections`, signals, commands (`Prefer: wait`), `command-executions/{id}`, `deleteConnection`.
  - Typed `SmartcarError` (including 429 `retry-after`), webhook HMAC, and single-use `SmartcarConnectSessions`.
  - The same file is copied (package aside) into `vehicle-access/` and `jaecoo-companion/`; keep the copies in sync.
- `service/GarageService.kt` holds the per-install logic:
  - Connect via a session: `state` plus `externalId`, then `/connections?filter[user.externalId]`, so the link is never based on a client claim.
  - Owned vehicles; signals mapped to `VehicleState` with `capabilities`.
  - Commands with single-flight, execution tracking and the `confirmed` read-back. EXPIRED is never success.
  - Disconnect and webhooks.
- `auth/AccountAuth.kt`: email + password accounts (`/api/auth/signup|login|refresh|logout|password/change|password/forgot|password/reset`, `GET/DELETE /api/account`).
  - PBKDF2 hashes, with per-email and per-IP rate limits.
  - The JWT carries `sub` (account) and `sid` (device session), and the `user` auth checks that the session still exists, so logout and password changes apply at once.
  - Account deletion revokes the Smartcar connections first.
- `db/Store.kt` uses plain portable JDBC (H2 or Postgres; upserts are delete plus insert in a transaction) and reconnects on dropped connections.
  - Tables: `accounts`, `sessions`, `password_resets`, `owner_vehicles`, `owner_commands`.
  - Every `/api/vehicles*` route is scoped to the caller's account; other accounts get 404.
- `service/CompatibilityService.kt` (`GET /api/brands?region=US|CA|EUROPE`, `GET /api/countries`) reads Smartcar's public Compatibility API.
  - It folds results per make (code = id prefix, e.g. `MERCEDES_BENZ`, which is what Connect's `make` takes) and caches for 24 h.
  - Its client needs `ContentEncoding`, because the API gzips even when not asked.
  - Fallback: `resources/brands-fallback.json`.
- Connect sessions take optional `{make, country}`. The app passes them to the SDK as `setMakeBypass` and `setFlags("country:XX")`; the country only when Smartcar supports it. `completeConnect` retries `/connections` a few times, because new connections appear late.
- `ApiModels.kt` holds the app-facing DTOs (`VehicleSummary`, `VehicleState`, `CommandResult`, `SessionDto`, `ConnectSessionDto`, …), which **must stay in sync with `app/.../data/remote/Dto.kt`**. `VehicleSummary.userId` is always "", so the Smartcar user id never reaches the app.
- `Application.kt` maps `ApiException` to `ErrorResponse` (with `Retry-After`). Routes: `routes/VehicleRoutes.kt` (session, connect, vehicles, webhooks) and `routes/CommandRoutes.kt`.
- Report and remaining Smartcar-simulator steps: `docs/SMARTCAR_INTEGRATION_REPORT.md`.
- Ktor 2.3.x quirk: the CallLogging package is spelled `io.ktor.server.plugins.callloging`.

### Android (`app/src/main/java/com/smartgarage/android/`)

- Manual DI (no Hilt): `SmartGarageApp` builds an `AppContainer` (BackendApi, VehicleRepository, SettingsStore) and keeps the backend URL synced from settings. ViewModels get it through `CreationExtras.appContainer` (`ui/ContainerProvider.kt`).
- Data layer: `data/remote/BackendApi.kt` (Ktor client, OkHttp engine) → `data/VehicleRepository.kt`. Errors surface as `BackendException`.
  - `BackendApi` holds the account session and exposes `account: StateFlow<String?>` (the email, or null when signed out). It refreshes on a 401; a dead refresh token signs the user out. Tokens live in `SessionVault` (AES-GCM key in the Android Keystore).
  - `data/AccountRepository.kt` wraps the account and brand/country calls.
  - The repository follows PENDING commands by execution id; it never resends them.
- Adaptive UI: `MainActivity` computes a `WindowSizeClass`, and `ui/navigation/AppScaffold.kt` switches between a bottom bar (compact), a navigation rail (medium), and a rail with a two-pane garage list/detail (expanded). Keep new screens working in all three layouts.
- Screens: `ui/garage`, `ui/vehicle` (signals + commands), `ui/connect`, `ui/settings`. Shared composables are in `ui/components/UiComponents.kt`.
  - `ui/connect` runs Smartcar Connect via `smartcar-auth` 4.4.0 with `responseType "none"`. The mode, client id, redirect URI, state and externalId come from the backend's session.
- smartcar-auth 4.4.0 notes: `SmartcarCallback.handleResponse` takes a **nullable** `SmartcarResponse?` (null means cancelled). The SDK handles the OAuth redirect internally, so there is no app-side intent-filter.

## Testing against the Smartcar Simulator

Simulated vehicles created in the Dashboard carry no `externalId`, so when `SMARTCAR_MODE=simulated` and Connect reports nothing for the session's externalId, `GarageService.completeConnect` falls back to linking the app's `mode=simulated` connections (never live ones). Connect's `SMARTCAR_CONNECT_CLIENT_ID` is the Dashboard **application id** (UUID) and its redirect `sc<appId>://exchange` must be registered and **published** in Dashboard → Configuration; `SMARTCAR_CLIENT_ID`/`SECRET` must be the M2M credentials of that same app. Start the backend, open the app, and the car shows up in Garage. To check that reads work, change a signal in the Dashboard's Vehicle state tab, publish it, and refresh the app.

## UI (redesign, 2026-12)

- Dark-only "night garage" design matching `design/App UI.png`: tokens in `ui/theme/Color.kt` (`G.*`), components in `ui/components/UiComponents.kt` (car images `res/drawable-nodpi/car_top.png` and `car_side.png` are cut from `design/App UI.png`).
- Navigation: `ui/navigation/AppScaffold.kt` (`AppModel` + one NavHost, bottom bar Home/Garage/Location/Activity/Settings). Screens are grouped per tab in `ui/screens/*Screens.kt` as `NavGraphBuilder` extensions.
- Smartcar Connect logic lives in `ui/connect/ConnectScreen.kt` as `rememberSmartcarConnect` (launcher takes make + country).
- Auth gate in `AppScaffold`: when `account` turns null, the app resets to `Routes.SIGN_IN` (only `Routes.ENTRY` screens are reachable signed out). Sign-in/up/forgot are in `ui/screens/EntryScreens.kt`.
- Add car (`GarageScreens.kt`): country (`AddCar` object; "My country isn't listed" → pick the market) → brand list from `/api/brands` → compatibility summary → Connect. Commands only show "successful" when `CommandResult.confirmed != false` (`VehicleViewModel.outcome`).
- Features Smartcar doesn't provide (profile/account, documents, expenses, service records, parking, notifications, odometer-derived trips) are stored on-device only in `data/local/LocalStore.kt`. Unsupported controls (engine, horn, lights, trunk, climate, windows) are shown disabled, never faked.
- VehicleAccess and JAECOO Companion were moved out of this repo (archive: `E:\SmartCar-archive-2026-12-16.zip`).
