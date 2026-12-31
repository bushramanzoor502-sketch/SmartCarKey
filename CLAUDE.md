# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project

SmartGarage: a connected-car app built on the official Smartcar platform. The repo root **is** the Android Gradle project (`app/`, `settings.gradle.kts`, `gradlew`). It is a Jetpack Compose (Material 3) app that talks **only** to a backend, never to Smartcar directly; the Smartcar client secret must never be put in the app.

The backend is Firebase project **Smart key** (`smart-key-a3e9f`, region `us-central1`): Authentication (email + password), Cloud Functions in `functions/`, Firestore and Cloud Messaging. `Firebase_Integration.md` is the runbook; its "Status" section says what is still open. The former Ktor backend is in git at `d5bb7cb` (`backend/`); the app before the move is at tag `pre-firebase`. Keep Smartcar on API v3 (don't change Smartcar APIs).

## Toolchain (this machine)

Gradle needs JDK 17 or 21 (`java -version`; otherwise set `JAVA_HOME` to one under `~/.gradle/jdks`). The Firestore emulator needs Java 21, the functions Node 24.

Android SDK: `%LOCALAPPDATA%\Android\Sdk` (adb in `platform-tools/`).

## Commands

```bash
./gradlew :app:assembleDebug    # APK -> app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleFast     # APK -> app/build/outputs/apk/fast/app-fast.apk
```

`fast` is the release build (R8, not debuggable) signed with the debug key: use it to try the app on a phone or to judge smoothness, because debug builds run Compose several times slower. It installs over a debug build.

The app has no test source sets or lint configs yet.

```bash
cd functions
npm run typecheck   # source and tests
npm test            # Jest against the Firestore emulator, with a pretend Smartcar
npm run e2e         # real HTTP through the Auth, Functions and Firestore emulators
firebase deploy --only functions            # from the repo root; also firestore, auth
firebase functions:log
```

If a deploy stops with "User code failed to load ... Timeout after 10000", the computer is busy: set `FUNCTIONS_DISCOVERY_TIMEOUT=120`. A function whose first deploy failed must be deleted and deployed again, because public access is only set on creation (otherwise calls get an HTML 401/403).

## Configuration

- `app/google-services.json` (gitignored) is required to build. Get it again with `firebase apps:sdkconfig ANDROID <app id> -o app/google-services.json`.
- `local.properties` (root): `MAPS_API_KEY` goes to the manifest as the Google Maps key.
- `functions/.env`: non-secret backend settings (Smartcar ids, `SMARTCAR_MODE`, `ENFORCE_APP_CHECK`). It is committed, so never put a secret in it. Secrets are `SMARTCAR_CLIENT_SECRET` and `SMARTCAR_MANAGEMENT_TOKEN` in Secret Manager; the value `not-configured` means not set yet. Redeploy after changing either.
- `ENFORCE_APP_CHECK` must be `true` before `SMARTCAR_MODE=live`. Debug and fast builds use a debug token (`src/appCheckDebug`), release builds Play Integrity (`src/release`).

## Backend (`functions/src/`)

- `index.ts` exports the callables and `smartcarWebhook`. The user is always `request.auth.uid`; `brands` and `countries` work signed out. Errors carry `details.code`/`details.status`, which `BackendErrors.kt` turns into messages.
- `garage.ts` has the rules that matter: a command is sent once and never resent, one at a time per car (`locks/`), confirmed by reading the car back; EXPIRED is never success; no answer is `timeout` (unknown), not a failure; another user's car is `vehicle_not_found`.
- `models.ts` must match `Dto.kt`. Firestore is closed to clients; only functions use it. Smartcar's user id is stored per car as `scUserId` and never sent to the app.
- Pushes carry only a type and the vehicle id.

## Architecture (`app/src/main/java/com/smartgarage/android/`)

- Manual DI (no Hilt): `SmartGarageApp` builds an `AppContainer` (FirebaseBackend, VehicleRepository, SettingsStore). ViewModels get it via `CreationExtras.appContainer` (`ui/ContainerProvider.kt`).
- Data: `data/remote/FirebaseBackend.kt` (Auth, callables with a 120 s limit, push token) → `data/VehicleRepository.kt`. Errors surface as `BackendException` (`BackendErrors.kt`).
  - Every call goes through `data/remote/Reach.kt`: IO dispatcher, fails at once when there is no internet, and turns failures into a `BackendException` with a message for the user. A command that times out counts as PENDING, not failed.
  - `FirebaseBackend` exposes `account: StateFlow<String?>` from the Auth state; an expired session signs out.
  - `push/SmartGarageMessagingService.kt`: a push makes the open app refresh that car (`VehicleRepository.changed`), and shows a notification when the app is in the background and vehicle alerts are on.
  - `data/AccountRepository.kt` wraps account and brand/country calls. DTOs are in `data/remote/Dto.kt`.
  - The repository follows PENDING commands by execution id; it never resends them.
- `ui/connect/ConnectScreen.kt` (`rememberSmartcarConnect`) runs Smartcar Connect via `smartcar-auth` 4.4.0 with `responseType "none"`; mode/client id/redirect/state/externalId come from the backend session. `SmartcarCallback.handleResponse` takes a nullable `SmartcarResponse?` (null = cancelled); no app-side intent-filter needed.
- Commands show "successful" only when `CommandResult.confirmed != false` (`VehicleViewModel.outcome`).

## UI

- Weak phones (`Device.isWeak`: under about 3 GB RAM or up to 4 cores) get 30 fps scenes and short fades between screens. Scenes must not build gradients or paths per frame: use `glow()` and `drawWithCache`. Load pictures with `Art()`/`rememberArtBitmap()`, which decode in the background.
- Navigate with `app.go`/`app.back`; they ignore the second of two quick taps.

- Dark-only "night garage" design matching `design/App UI.png`: tokens in `ui/theme/Color.kt` (`G.*`), components in `ui/components/UiComponents.kt` (car images `res/drawable-nodpi/car_top.png`, `car_side.png`).
- Navigation: `ui/navigation/AppScaffold.kt` (`AppModel` + one NavHost, bottom bar Vehicle/Drive/Trips = `Routes.HOME`/`LOCATION`/`ACTIVITY`); The bar lies over the screens and only fades; `screen()` gives each route its own fixed bottom room, so nothing resizes during transitions. Profile (`Routes.SETTINGS`) opens from the avatar, Garage from Vehicle/Profile. Wider windows get a centred 620 dp column. Screens are grouped in `ui/screens/*Screens.kt` as `NavGraphBuilder` extensions.
- Vehicle tab is `ui/screens/CockpitDashboard.kt`: car from above in a pager (swiping makes that car the default), "Add a car" card under the header, rectangular tool cards on both sides, lock/unlock below. App messages (`app.toast`) are a pill that fades in above the bottom bar (`Messages` in `AppScaffold.kt`; green when `good`); nothing may slide up from under the bar. When a signed-out user taps connect (`app.signInNeeded`), the Sign in screen itself says why. Dashboard taps use `waveClickable`/`TouchWave` (`ui/components/TouchWave.kt`). Lock/unlock stay disabled until the car on screen is the default one.
- First run (`ui/screens/OnboardingScreens.kt`): intro pages → let's go (auto-advances) → make → model → year → setup → all set → permissions (three switch cards; Continue always works, whatever is on) → Vehicle. The dashboard and these screens fit without scrolling through `FitColumn`. Its animation helpers, splash road and wheel are in `OnboardingMotion.kt`; the live scenes of the intro pages, setup, success and permissions are drawn in `OnboardingScenes.kt` from one seconds clock. "Add a car" reuses make/model/year; the list is bundled in `data/CarCatalog.kt` and the car is stored on-device as a `MANUAL_VEHICLE` record (`category` = year).
- Artwork `res/drawable-nodpi/art_*.webp` fades into `G.Bg`, so place it on that color. Always draw it with `Art()` in `UiComponents.kt` (cached, mipmapped so it stays smooth when shrunk).
- Auth: the app can be browsed signed out; connecting a car goes through `connectCar()` (Sign in first). When `account` turns null the app resets to `Routes.SIGN_IN`; sign-in/up/forgot in `ui/screens/EntryScreens.kt`.
- Connect a car (`GarageScreens.kt`): country → brand list → compatibility summary → Connect.
- Drive tab and saved parking are in `ui/screens/ParkingMap.kt`: Google Map (maps-compose, style `res/raw/map_night.json`); "I parked here" stores the phone's fresh GPS position as a `PARKING` record (`category` = car id, `notes` = address). `StillMap` is the same map without gestures for scrolling pages (Trips example route, trip stops, car details).
- Features Smartcar doesn't provide are stored on-device in `data/local/LocalStore.kt`. Unsupported controls (engine, horn, lights, trunk, climate, windows, sunroof) are shown disabled, never faked.
