# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

SmartGarage: a connected-car app built on the official Smartcar platform. The repo root **is** the Android Gradle project (`app/`, `settings.gradle.kts`, `gradlew`). It is a Jetpack Compose (Material 3) app that talks **only** to a backend, never to Smartcar directly; the Smartcar client secret must never be put in the app.

The former Ktor backend (`backend/`, Smartcar Vehicle API **v3** proxy with app token) was removed on 2026-12-29 and archived at `E:\SmartCar-backend-archive-2026-12-29.zip` (includes its `.env`). The planned replacement is Firebase (Cloud Functions + Firestore + Auth + FCM), described in `Firebase_Integration.md`. Until that exists the app cannot sign in or send commands. Keep Smartcar on API v3 (don't change Smartcar APIs).

## Toolchain (this machine)

There is no system Gradle and the PATH Java is 20, so set JDK 21 first:

```bash
export JAVA_HOME="C:/Users/hp/.gradle/jdks/eclipse_adoptium-21-amd64-windows.2"
```

Android SDK: `C:\Users\hp\AppData\Local\Android\Sdk` (adb in `platform-tools/`).

## Commands

```bash
./gradlew :app:assembleDebug    # APK -> app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The app has no test source sets or lint configs yet.

## Configuration

- `local.properties` (root) → BuildConfig: `BACKEND_BASE_URL`, optional `SMARTCAR_CLIENT_ID` / `SMARTCAR_REDIRECT_URI` (enables in-app Smartcar Connect), `APP_API_KEY` (sent by `BackendApi` as `X-App-Key`), `SMARTCAR_MODE` (`live` default / `simulated`). Cleartext HTTP only in debug builds (`usesCleartext` manifest placeholder).
- The backend URL can be changed at runtime in Settings (DataStore, overrides BuildConfig).

## Architecture (`app/src/main/java/com/smartgarage/android/`)

- Manual DI (no Hilt): `SmartGarageApp` builds an `AppContainer` (BackendApi, VehicleRepository, SettingsStore). ViewModels get it via `CreationExtras.appContainer` (`ui/ContainerProvider.kt`).
- Data: `data/remote/BackendApi.kt` (Ktor client, OkHttp engine; connect timeout 5 s, request 120 s) → `data/VehicleRepository.kt`. Errors surface as `BackendException`.
  - `BackendApi` holds the account session, exposes `account: StateFlow<String?>`, refreshes on 401; tokens live in `SessionVault` (AES-GCM key in Android Keystore).
  - `data/AccountRepository.kt` wraps account and brand/country calls. DTOs are in `data/remote/Dto.kt`.
  - The repository follows PENDING commands by execution id; it never resends them.
- `ui/connect/ConnectScreen.kt` (`rememberSmartcarConnect`) runs Smartcar Connect via `smartcar-auth` 4.4.0 with `responseType "none"`; mode/client id/redirect/state/externalId come from the backend session. `SmartcarCallback.handleResponse` takes a nullable `SmartcarResponse?` (null = cancelled); no app-side intent-filter needed.
- Commands show "successful" only when `CommandResult.confirmed != false` (`VehicleViewModel.outcome`).

## UI

- Dark-only "night garage" design matching `design/App UI.png`: tokens in `ui/theme/Color.kt` (`G.*`), components in `ui/components/UiComponents.kt` (car images `res/drawable-nodpi/car_top.png`, `car_side.png`).
- Navigation: `ui/navigation/AppScaffold.kt` (`AppModel` + one NavHost, bottom bar Home/Garage/Location/Activity/Settings); adaptive bottom bar / rail / two-pane by `WindowSizeClass` — keep new screens working in all three. Screens are grouped per tab in `ui/screens/*Screens.kt` as `NavGraphBuilder` extensions.
- Auth gate: when `account` turns null the app resets to `Routes.SIGN_IN`; sign-in/up/forgot in `ui/screens/EntryScreens.kt`.
- Add car (`GarageScreens.kt`): country → brand list → compatibility summary → Connect.
- Features Smartcar doesn't provide are stored on-device in `data/local/LocalStore.kt`. Unsupported controls (engine, horn, lights, trunk, climate, windows, sunroof) are shown disabled, never faked.
