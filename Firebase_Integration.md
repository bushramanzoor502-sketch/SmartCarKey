# Key Connect architecture: SmartGarage on Firebase (Blaze) + Smartcar API v3

This is the runbook for moving SmartGarage onto the **Key Connect architecture**: a Jetpack Compose app, a Firebase Blaze backend, and the Smartcar API. After the move, the only paid platforms left are Firebase (Blaze) and Smartcar. Work through it top to bottom and tick the boxes as you go. **Do not start step 8 (Cleanup) until step 7 passes.**

> Written 2026-12-22, from knowledge rather than live docs. Before you start, check current Firebase pricing, quotas and SDK versions on firebase.google.com, and the Smartcar v3 reference on smartcar.com/docs.

> **Status, 2026-12-30.** Project `smart-key-a3e9f`, region `us-central1`, branch `firebase-integration`. Live: Firestore, Email/Password sign-in and all 13 functions. The app uses them; sign-up, sign-in, password change, brands and account deletion were checked against the live project. Webhook URL: `https://us-central1-smart-key-a3e9f.cloudfunctions.net/smartcarWebhook`.
>
> **Still open:** Smartcar keys (`functions/.env` and the two secrets, now placeholders), the Smartcar webhook URL, a real Connect and command test in the Simulator, a billing budget alert, Play Integrity and `ENFORCE_APP_CHECK=true` (before any live car), and the outside shutdowns in step 8.
>
> **Where the code differs from the text below:**
> - Functions run on Node 24, because Node 20 can no longer be deployed.
> - `externalId` is new for every Connect session. `scUserId` is Smartcar's own user id, stored with each car next to `permissions` and `powertrainType`.
> - `connections/{uid}_{vehicleId}` holds `{ uid, vehicleId, scUserId }`. Smartcar's webhook has no connection id, so owners are found by car and Smartcar user.
> - Smartcar has no webhook for command results, so pushes are only `vehicle_state`. `VERIFY` must be signed too.
> - `lastState` isn't stored: nothing reads it, and it would keep locations and VINs.
> - `brands` and `countries` work without signing in.
> - Reconnecting a car revokes its previous connection.

---

## 0. Architecture

### 0.1 The three layers and six flows

```
 JETPACK COMPOSE APP                FIREBASE BLAZE (BACKEND)               SMARTCAR API & OEM VEHICLES
 ───────────────────                ────────────────────────               ───────────────────────────
 Firebase Auth SDK ──1. Auth Login──▶ Firebase Authentication
   (sign in, ID token)                (verifies ID token → uid)
        │                                   │
 Smartcar Connect SDK ─2. OEM Connect─▶ Cloud Functions (callable)   ◀─3. App token & secrets─▶ Smartcar Connect
   (OEM login + consent)                • createConnectSession                                   (OEM login + consent)
        │                               • linkVehicle                                         Smartcar API v3
        │                               • sendCommand / getExecution                            /v3/connections
        │                               • getVehicle, listVehicles, …                           vehicles/{id}/signals
        │                             Secret Manager (client secret,                            vehicles/{id}/commands
        │                               management token)                                       command-executions/{id}
        │                                   │ 4. Firestore mapping                                  │
 App UI / Dashboard ─5. Command Proxy─▶ Cloud Firestore users/{uid}       ◀──────────────────  Webhook engine
   Lock/Unlock, Charging,               (scUserId, vehicleIds,                                   (SC-Signature)
   Live telemetry,                       lastUpdated, fcmTokens)                                    │
   Sunroof (shown disabled)                 │                                                 OEM connected vehicles
        ▲                             Firebase Cloud Messaging ◀─6. Webhook & FCM push──────────────┘
        └──────── push ──────────────  (data messages to the app)
```

| # | Flow | What really happens |
|---|---|---|
| 1 | Auth Login | The app signs in with the Firebase Auth SDK (email + password). Every callable receives the ID token automatically, and Functions read `request.auth.uid`. |
| 2 | OEM Connect | The app calls `createConnectSession`, which returns `state`, `externalId`, the client id, the redirect URI and the mode. The app then launches the Smartcar Connect SDK (`smartcar-auth` 4.4.0, `responseType "none"`). The user logs into the OEM account and approves. |
| 3 | App token & secrets | Functions get a **client_credentials application token** from Smartcar using the client id and secret from Secret Manager. The token is cached in `system/smartcarToken` and renewed 60 s before expiry. There is **no per-user token and no auth-code exchange** (see 0.3). |
| 4 | Firestore mapping | `linkVehicle({state})` finds the new connection through `/v3/connections?filter[user.externalId]=…`, then writes `users/{uid}` (`scUserId`, `vehicleIds`, `lastUpdated`) and `users/{uid}/vehicles/{vehicleId}`. |
| 5 | Command proxy | `sendCommand({vehicleId, command})` checks that the vehicle belongs to `uid`, then calls the v3 command endpoint (`Prefer: wait`). It follows the execution, confirms the result by reading the signals back, and saves it in `users/{uid}/commands`. |
| 6 | Webhook & FCM push | Smartcar POSTs events to `smartcarWebhook`. The function verifies `SC-Signature`, finds the owner, updates Firestore, and sends an FCM data message. The app then refreshes the vehicle state. |

### 0.2 Today vs. after the migration

| Today | After migration |
|---|---|
| Ktor (Netty) server in `backend/` (Render / Cloudflare tunnel) | **Cloud Functions 2nd gen (TypeScript)** in `functions/` |
| Neon Postgres / H2 (`db/Store.kt`) | **Cloud Firestore** |
| `AccountAuth.kt` (PBKDF2, JWT, sessions, rate limits) | **Firebase Authentication** (Email/Password) |
| Resend password-reset emails | Firebase Auth built-in reset email |
| `X-App-Key` header + JWT | Firebase ID token (automatic) + **App Check** (Play Integrity) |
| `backend/.env` secrets | **Secret Manager** (`defineSecret`) + `functions/.env` for non-secret config |
| No push (the app polls) | **Firebase Cloud Messaging** (webhook → push) |
| `render.yaml` + `backend/Dockerfile` | `firebase deploy` |
| Android Ktor client (`BackendApi.kt`) + `SessionVault` | Firebase Android SDK (Auth, Functions, Messaging) |

The rule that does not change: **the Smartcar client secret never goes into the Android app.** It lives only in Secret Manager and is read inside Functions.

These stay the same: Smartcar Vehicle API **v3**, the Smartcar Connect flow, the Compose UI, and `LocalStore.kt`.

### 0.3 Diagram labels vs. the real Smartcar API (read this first)

The diagram is a high-level picture. Build what the right-hand column of this table says:

| Diagram says | What is actually built, and why |
|---|---|
| `linkVehicle()`: "receives sc-user-id / auth code, exchanges for tokens" | In v3 with an **application token** (client_credentials), Connect runs with `responseType "none"`, so there is no authorization code to exchange. `linkVehicle` receives only the single-use `state`, then finds the connection server-side by the session's `externalId`. The app is never trusted to say which car it linked. |
| Firestore field `tokens` | There are **no per-user Smartcar tokens** to store. The only token is the app token, kept server-only in `system/smartcarToken`. The `users/{uid}` document stores `fcmTokens` (push tokens) instead. |
| `/vehicles/{id}/lock`, `/unlock`, `/charge`, `/status` ("API v3 / v2.0") | Use **v3 only**, exactly as `backend/.../smartcar/SmartcarV3.kt` does today: `POST vehicles/{id}/commands` with `Prefer: wait`, `GET command-executions/{id}`, and `GET vehicles/{id}/signals` for status, charging and telemetry. Do not mix in v2.0 endpoints. |
| Secret Manager "stores Smartcar Client ID & Client Secret" | `SMARTCAR_CLIENT_SECRET` and `SMARTCAR_MANAGEMENT_TOKEN` go in Secret Manager. The client id is not secret, so it can live in `defineString`; putting it in Secret Manager too is fine. |
| Dashboard "Sunroof" | Smartcar has **no sunroof command**. Show the control disabled with "Not supported by Smartcar", like the other unsupported controls. Never fake it. |
| "Pushes live vehicle status" | A push comes only when Smartcar sends a webhook (signal changes or command updates you subscribed to). It is not a continuous live stream. The app still loads the full state with `getVehicle` when it opens or refreshes. |

---

## 1. Prerequisites

- [ ] Upgrade the Firebase project to the **Blaze** plan. Functions on the free Spark plan cannot call `api.smartcar.com`.
- [ ] In Google Cloud Billing → Budgets, add a budget alert (for example $5/month with 50/90/100% alerts).
- [ ] Install Node.js 20 LTS and `npm i -g firebase-tools`, then run `firebase login`.
- [ ] In the Firebase console, add an Android app with package `com.smartgarage.android`.
- [ ] Add the debug and release **SHA-1 and SHA-256** fingerprints (`./gradlew signingReport`).
- [ ] Download `google-services.json` to `app/`. It is not a secret, but keep it out of public repos if you prefer.
- [ ] Check that **Cloud Messaging** is enabled for the project (Project settings → Cloud Messaging → *Firebase Cloud Messaging API (V1)*: Enabled). FCM is free.

## 2. Firebase project setup

- [ ] **Authentication** → Sign-in method → enable **Email/Password**. Under Templates, customize the password-reset email (sender name, app name).
- [ ] **Firestore** → create the database in production mode. Pick a region close to your users (for example `europe-west1` or `us-central1`) and use **the same region for Functions**. A database far from the functions makes every request slow (each round trip to the current Sydney database costs about 0.25 s).
- [ ] **App Check** → register the Android app with **Play Integrity**, and add a debug token for emulator and debug builds.
- [ ] FCM needs no extra console setup: it uses the same `google-services.json`, and Functions send through the Admin SDK.
- [ ] At the repo root, run `firebase init` and choose **Functions (TypeScript, ESLint)**, **Firestore** and **Emulators** (Auth, Functions, Firestore). This creates `firebase.json`, `.firebaserc`, `firestore.rules`, `firestore.indexes.json` and `functions/`.

## 3. Firestore data model

This maps the tables in `backend/.../db/Store.kt`:

| Old table / state | Firestore |
|---|---|
| `accounts` | `users/{uid}`: `{ email, scUserId, vehicleIds: string[], fcmTokens: string[], createdAt, lastUpdated }`<br>`uid` is the Firebase Auth uid. `scUserId` is the random Smartcar `externalId` created for this user; it is never sent to the app. |
| `owner_vehicles` | `users/{uid}/vehicles/{vehicleId}`: `{ connectionId, make, model, year, mode, linkedAt, lastState?, lastUpdated }`<br>Keep `vehicleIds` on the parent document in sync, with `FieldValue.arrayUnion` / `arrayRemove` in the same batch. |
| `owner_commands` | `users/{uid}/commands/{commandId}`: `{ vehicleId, type, executionId, status, confirmed, createdAt, updatedAt }` |
| `sessions` | **Dropped**: Firebase Auth manages sessions and refresh tokens. |
| `password_resets` | **Dropped**: Firebase Auth sends the reset emails. |
| (in-memory) app token | `system/smartcarToken`: `{ accessToken, expiresAt }`. It is the **only** Smartcar token, shared by all users and readable only by Functions. |
| (in-memory) `SmartcarConnectSessions` | `connectSessions/{state}`: `{ uid, externalId, make, country, expiresAt }`. Single use: it is deleted inside the `linkVehicle` transaction, and a TTL policy on `expiresAt` removes leftovers. |
| (in-memory) compatibility cache | `compatCache/{region}`: `{ brands, fetchedAt }` (24 h) |
| (in-memory) single-flight lock | `locks/{uid_vehicleId}`: taken inside a transaction, with `expiresAt` |
| (new) webhook lookup | `connections/{connectionId}`: `{ uid, vehicleId }`. It lets the webhook find the owner without a collection-group query. |

`firestore.rules`: clients never touch Firestore. Only Functions do, through the Admin SDK, which bypasses rules.

```
rules_version = '2';
service cloud.firestore {
  match /databases/{db}/documents {
    match /{document=**} { allow read, write: if false; }
  }
}
```

- [ ] Enable a TTL policy on `connectSessions.expiresAt` and `locks.expiresAt` (console → Firestore → TTL).

## 4. Port the backend to Cloud Functions

Layout of `functions/src/`. Each new file ports one existing Kotlin file, so port the logic rather than redesign it:

| New file | Ported from | Must keep |
|---|---|---|
| `config.ts` | `Config.kt` | `defineSecret('SMARTCAR_CLIENT_SECRET')` and `defineSecret('SMARTCAR_MANAGEMENT_TOKEN')`.<br>`defineString` for `SMARTCAR_CLIENT_ID`, `SC_UNIT_SYSTEM`, `SC_VEHICLE_MODE`, `SMARTCAR_MODE`, `SMARTCAR_REDIRECT_URI`, `SMARTCAR_CONNECT_CLIENT_ID`. |
| `smartcar.ts` | `smartcar/SmartcarV3.kt` | The `client_credentials` app token, cached in `system/smartcarToken`, renewed 60 s early, with one retry after a 401.<br>Paginated `/connections` (`filter[user.externalId]`), signals, commands (`Prefer: wait`), `command-executions/{id}` and `deleteConnection`.<br>Typed `SmartcarError`, including 429 + `retry-after`.<br>`SC-Signature` HMAC verification. |
| `garage.ts` | `service/GarageService.kt` | Connect session (`state` + `externalId`).<br>`linkVehicle` retries `/connections` a few times, because new connections appear late. Simulated fallback: it links only `mode=simulated` connections, never live ones.<br>Signals → `VehicleState` with `capabilities`.<br>Commands with single-flight, execution tracking and the `confirmed` read-back. Run the command save and the read-back in parallel. **EXPIRED is never success.**<br>Disconnect. |
| `compat.ts` | `service/CompatibilityService.kt` | Compatibility API (gzip), folded per make (code = id prefix, e.g. `MERCEDES_BENZ`), 24 h cache, fallback to `brands-fallback.json` (copy it from `backend/src/main/resources/`). |
| `push.ts` | (new) | `sendToUser(uid, data)`: reads `users/{uid}.fcmTokens` and calls `admin.messaging().sendEachForMulticast({ tokens, data, android: { priority: 'high' } })`. Tokens that fail with `messaging/registration-token-not-registered` or `invalid-registration-token` are removed with `arrayRemove`. |
| `webhook.ts` | webhook part of `VehicleRoutes.kt` / `GarageService.kt` | Answers the verification challenge and verifies `SC-Signature`. Finds the owner through `connections/{connectionId}`, updates `lastState`/`lastUpdated` or the matching command row, then calls `sendToUser`. |
| `account.ts` | parts of `auth/AccountAuth.kt` | `deleteAccount`, in this order: revoke all Smartcar connections → delete `users/{uid}` (subcollections included, with `firestore.recursiveDelete`) and its `connections/*` entries → `admin.auth().deleteUser(uid)`. |
| `models.ts` | `ApiModels.kt` | The **exact same JSON shapes** as today (`VehicleSummary`, `VehicleState`, `CommandResult`, `ConnectSessionDto`, …). `VehicleSummary.userId` is always `""`. |
| `errors.ts` | `Application.kt` error mapping | Maps `ApiException`/`SmartcarError` to `HttpsError`: `not-found`, `resource-exhausted` (with `retryAfter` in `details`), `failed-precondition`, `unavailable`, … |
| `index.ts` | `routes/*.kt` | Exports the functions listed below. |

Every callable is `onCall({ region, enforceAppCheck: true, timeoutSeconds: 120, secrets: [...] })`. It throws `unauthenticated` if `request.auth` is missing, and scopes every read to `request.auth.uid`. Another user's vehicle returns `not-found`.

| Callable | Diagram name | Replaces route |
|---|---|---|
| `createConnectSession({make?, country?})` | (part of OEM Connect) | `POST /api/connect/session` |
| `linkVehicle({state})` | `linkVehicle()` | `POST /api/connect/complete` |
| `listVehicles()` | | `GET /api/vehicles` |
| `getVehicle({vehicleId})` | "status" / live telemetry | `GET /api/vehicles/{id}/state` |
| `sendCommand({vehicleId, command, percent?})` | `sendCommand()` | `POST /api/vehicles/{id}/commands/...` |
| `getExecution({vehicleId, executionId})` | | execution polling route |
| `disconnect({vehicleId})` | | `DELETE /api/vehicles/{id}` |
| `brands({region})`, `countries()` | | `GET /api/brands`, `GET /api/countries` |
| `registerDevice({fcmToken})` / `unregisterDevice({fcmToken})` | FCM | (new) `arrayUnion` / `arrayRemove` on `users/{uid}.fcmTokens` |
| `deleteAccount()` | | `DELETE /api/account` |

There is also one HTTP function, `smartcarWebhook = onRequest({ region, secrets: [SMARTCAR_MANAGEMENT_TOKEN] }, ...)`. It is open, with no App Check and no auth, because Smartcar calls it. Its security is the `SC-Signature` check. Read `req.rawBody` for the HMAC, never the re-serialized JSON. Answer quickly with 2xx, because slow responses cause Smartcar to retry.

Create `users/{uid}` (with a random `scUserId`) lazily in `createConnectSession`, or in an optional Auth `onCreate` trigger.

Steps:
- [ ] `cd functions && npm i firebase-admin firebase-functions` (Node 20's built-in `fetch` is enough).
- [ ] Port the files in this order: `config` → `smartcar` → `models`/`errors` → `compat` → `garage` → `push` → `webhook` → `account` → `index`.
- [ ] Set the secrets: `firebase functions:secrets:set SMARTCAR_CLIENT_SECRET` and `firebase functions:secrets:set SMARTCAR_MANAGEMENT_TOKEN`.
- [ ] Put the non-secret values in `functions/.env`. It is safe to commit, but never put a secret in it.
- [ ] Port the tests to Jest with a mocked `fetch` and Admin SDK: `GarageFlowTest` → `garage.test.ts`, `SmartcarV3Test` → `smartcar.test.ts`, plus `webhook.test.ts`. Cover:
  - token renewal and the 401 retry
  - 429 with `retry-after`
  - EXPIRED is never success
  - another user's vehicle returns 404
  - single-use connect `state`
  - the simulated fallback
  - the `SC-Signature` check (good and bad)
  - pruning of dead FCM tokens
- [ ] Run locally with `firebase emulators:start`. FCM is not emulated, so stub `sendToUser` in tests.

Note: `APP_API_KEY` and `JWT_SECRET` no longer exist. App Check and Firebase Auth replace them.

## 5. Android migration

- [ ] Gradle (root + `app/`): add the `com.google.gms.google-services` plugin and the Firebase BoM with:
  - `firebase-auth`
  - `firebase-functions`
  - `firebase-messaging`
  - `firebase-appcheck-playintegrity`
  - `firebase-appcheck-debug` (as `debugImplementation`)
- [ ] In `SmartGarageApp.onCreate`, install App Check: the Debug provider in debug builds, Play Integrity in release.
- [ ] Add `data/remote/FirebaseBackend.kt`. It **keeps the same public methods the repositories call today**, so ViewModels and screens don't change.
  - Each method calls `Firebase.functions(region).getHttpsCallable("name").call(map).await()` and decodes the result into the existing DTOs in `Dto.kt` with kotlinx.serialization (convert the map to `JsonElement`).
  - Map `FirebaseFunctionsException` codes to the existing `BackendException`, so the UI messages stay the same. `resource-exhausted` carries `retryAfter`.
  - Set `getHttpsCallable(...).setTimeout(120, SECONDS)`, because commands can wait up to 60 s.
- [ ] `AccountRepository` / account part of `BackendApi`:
  - sign-up: `createUserWithEmailAndPassword`
  - login: `signInWithEmailAndPassword`
  - logout: `unregisterDevice` first, then `signOut()`
  - forgot password: `sendPasswordResetEmail(email)`. The reset-code screen is no longer needed, because the user resets through the emailed link.
  - change password: `reauthenticate(EmailAuthProvider.getCredential(...))` + `updatePassword`
  - `account: StateFlow<String?>` is fed from `FirebaseAuth.AuthStateListener`, so the `AppScaffold` auth gate keeps working.
  - delete account: the `deleteAccount` callable, then `signOut()`.
- [ ] Connect: `ConnectScreen` keeps using `smartcar-auth` 4.4.0 with the values from `createConnectSession`. On the SDK callback it calls `linkVehicle({state})` instead of `/api/connect/complete`.
- [ ] **FCM (flow 6):**
  - Add a `SmartGarageMessagingService : FirebaseMessagingService` and register it in the manifest with the `com.google.firebase.MESSAGING_EVENT` intent filter.
  - `onNewToken(token)`: if signed in, call `registerDevice({fcmToken})`. Also call it after every login, using `FirebaseMessaging.getInstance().token.await()`.
  - `onMessageReceived`: read `data.type` (`vehicle_state` or `command`) and `data.vehicleId`.
    - Tell `VehicleRepository` to refresh that vehicle, through a `SharedFlow` the ViewModels already collect.
    - Show a notification only when the app is in the background (for example "Car locked", or "Command failed").
  - Create a notification channel (`vehicle_updates`) in `SmartGarageApp.onCreate`.
  - On Android 13+ (API 33), declare `POST_NOTIFICATIONS` and request it once, for example after the first car is added. If the user refuses, the data messages still refresh the app while it is open.
- [ ] Dashboard: Lock/Unlock and Charging status use the existing commands and signals; Live telemetry is the `getVehicle` state plus push refreshes. Add a **Sunroof** tile that is always disabled ("Not supported by Smartcar").
- [ ] `AppContainer`: swap `BackendApi` for `FirebaseBackend`, and remove the backend-URL syncing.
- [ ] Settings screen: remove the **Backend URL** field.
- [ ] `app/build.gradle.kts`: remove the `BACKEND_BASE_URL` and `APP_API_KEY` BuildConfig fields and the `usesCleartext` placeholder.
- [ ] To test against the emulators (debug only): `Firebase.functions.useEmulator("10.0.2.2", 5001)` and `Firebase.auth.useEmulator("10.0.2.2", 9099)`.
- [ ] Check all three layouts: compact (bottom bar), medium (rail) and expanded (two-pane).

## 6. Data migration (existing users on Neon)

**Recommended: a fresh start.** The user base is small.
- [ ] Before switching, revoke every Smartcar connection stored in Neon, with a one-off script or the old `DELETE /api/account` path, so no orphan connections stay billed.
- [ ] Users sign up again in the new app and reconnect their cars with Add car.

Optional, to keep accounts: export `accounts` and import it with `firebase auth:import users.json --hash-algo=PBKDF2_SHA256 --rounds=<same as AccountAuth.kt> ...`, then copy `owner_vehicles` into `users/{uid}/vehicles` (and `connections/*`, `vehicleIds`) with an Admin SDK script.

## 7. Deploy and verify

- [ ] `git tag pre-firebase` (rollback point).
- [ ] `firebase deploy --only functions,firestore:rules,firestore:indexes`.
- [ ] Smartcar Dashboard → Webhooks: set the URL to the `smartcarWebhook` function URL, complete the verification challenge, and subscribe to the signals and command events the app uses.
- [ ] Smartcar Dashboard → Configuration: the redirect URIs stay the same, because Connect is unchanged.
- [ ] Build the release APK and install it on a real phone (Play Integrity needs a real device or a debug token).
- [ ] Test checklist with the Smartcar Simulator:
  - [ ] (1) Sign up, log out, log in
  - [ ] Forgot password: the email arrives and the reset works
  - [ ] Change password: other devices are signed out on their next token refresh
  - [ ] (2+4) Add car (country → brand → compatibility → Connect): the car appears in Garage, and `users/{uid}` has `scUserId`, `vehicleIds` and `lastUpdated`
  - [ ] (3) No Smartcar token or secret appears anywhere in the app or in `users/*`
  - [ ] (5) Lock/unlock shows "successful" only when `confirmed != false`
  - [ ] Charging status and telemetry match the Simulator's Vehicle state
  - [ ] (6) Change a signal in the Dashboard and publish it: the webhook fires and an FCM message arrives. The app refreshes in the foreground and shows a notification in the background.
  - [ ] The webhook rejects a request with a wrong `SC-Signature` (401)
  - [ ] The Sunroof control is visible but disabled
  - [ ] A second account cannot see the first account's vehicle
  - [ ] Disconnect the car, then delete the account: the Smartcar connection is revoked and `users/{uid}` is gone
- [ ] Watch it for a day or two: check Functions errors in the console and `firebase functions:log`, and that billing stays within the free tier.

## 8. Cleanup: remove ALL old technology

Only after step 7 passes.

**Repository: delete these.**
- [ ] The whole `backend/` folder (Ktor/Netty, JDBC, H2, Postgres driver, PBKDF2/JWT auth, Resend client, `Dockerfile`, `.env`, `.env.example`, Gradle wrapper, Kotlin tests).
- [ ] `render.yaml`.
- [ ] Android:
  - the old `data/remote/BackendApi.kt` and `SessionVault`
  - the Ktor client and OkHttp dependencies, unless something else uses them
  - the backend-URL key in `SettingsStore`
  - `BACKEND_BASE_URL` and `APP_API_KEY` in `local.properties`
  - the cleartext manifest placeholder
  - the reset-code UI
- [ ] `.gitignore`: remove the `backend/...` entries, and add `functions/node_modules/`, `functions/lib/`, `.firebase/` and `*-debug.log`.
- [ ] Update `CLAUDE.md` (remove the backend/Render/Neon/Resend/`adb reverse` sections; document `functions/`, FCM, the emulators and `firebase deploy`) and `docs/SMARTCAR_INTEGRATION_REPORT.md`.
- [ ] Check that nothing is left:
  ```bash
  git grep -niE "ktor|netty|render\.yaml|neon|resend|APP_API_KEY|X-App-Key|JWT_SECRET|DATABASE_URL|BACKEND_BASE_URL|10\.0\.2\.2:8080|adb reverse|trycloudflare"
  ```
  It should return nothing, except the `useEmulator` lines if you kept them.
- [ ] `./gradlew :app:assembleRelease` and `cd functions && npm test` both pass.

**Outside the code: shut these down.**
- [ ] Stop the Cloudflare tunnel and local backend; delete the Render service and Blueprint.
- [ ] Neon: delete the project (after the backup from step 6, if you kept one).
- [ ] Resend: revoke the API key and remove the domain.
- [ ] Rotate the Smartcar client secret in the Dashboard, then run `firebase functions:secrets:set SMARTCAR_CLIENT_SECRET`.
- [ ] Commit: "Migrate to Firebase (Key Connect architecture); remove Ktor/Render/Neon/Resend".

## 9. Costs and limits (approximate; check the pricing page)

- **Functions:** about 2M invocations a month free, plus free compute time. Commands use `Prefer: wait`, so keep `timeoutSeconds` at 120 or more. Cold starts take 1–3 s; `minInstances: 1` removes them but costs money.
- **Firestore:** about 50k reads, 20k writes and 20k deletes a day free, plus 1 GiB of storage.
- **Auth:** email/password is free at this scale.
- **FCM:** free.
- **Secret Manager:** a few secrets cost cents at most.
- **Smartcar** is billed separately by Smartcar, and Firebase doesn't change that.

## 10. Rollback

Until step 8, the old backend still exists at the `pre-firebase` tag. If the Firebase version fails, reinstall an APK built from `pre-firebase` and start that backend again. After step 8, rolling back means checking out the tag and recreating the hosting and database.
