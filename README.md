# SmartGarage

A connected-car control app built on the **official Smartcar platform**. It lets you read live
vehicle state (battery/charge, range, odometer, location, tire pressure, fuel, lock status) and send
commands (lock/unlock, start/stop charge, set charge limit) to **every vehicle connected to your own
Smartcar application** — including the Simulator.

There is **no subscription or paywall**: it runs entirely on *your* Smartcar developer account.

> Smartcar is OAuth-gated by design: you can only reach vehicles whose owner has authorized your
> application through Smartcar Connect. This app controls your connected vehicles — it does not and
> cannot reach arbitrary cars.

## Architecture

```
┌──────────────────────┐        HTTPS/JSON        ┌───────────────────────┐      Smartcar v3
│  Android app (Compose)│  ───────────────────▶   │  Ktor backend          │  ──────────────▶  vehicle.api.smartcar.com
│  - Garage / Dashboard │                         │  - holds client secret │  iam.smartcar.com (token)
│  - Commands           │  ◀───────────────────   │  - app token (cached)  │
│  - Smartcar Connect   │     clean DTOs only      │  - proxies Vehicle API │
└──────────────────────┘                          └───────────────────────┘
```

The **client secret never leaves the backend**. The phone only ever talks to the backend and sees
clean DTOs — not Smartcar tokens.

- `backend/` — Kotlin + Ktor (Netty). Holds credentials, gets the application token
  (`client_credentials`), proxies the Smartcar Vehicle API **v3**.
- `android/` — Jetpack Compose (Material 3), fully adaptive for phones, foldables, tablets and
  desktop windows. Uses `com.smartcar.sdk:smartcar-auth:4.4.0` for the add-a-vehicle flow.

## Prerequisites

- **JDK 17 or 21** (this repo was built/verified with Adoptium 21). Point `JAVA_HOME` at it.
- **Android SDK** (platform 35, build-tools 35). For the app, `android/local.properties` must have a
  valid `sdk.dir`.
- A **Smartcar account** with an application (Client ID + Client Secret) and at least one Simulated
  vehicle (Dashboard → Simulator).

There is no system Gradle requirement — each module ships a Gradle **wrapper** (`gradlew` /
`gradlew.bat`). On Windows PowerShell, set the JDK first, e.g.:

```powershell
$env:JAVA_HOME = "C:\Users\<you>\.gradle\jdks\eclipse_adoptium-21-amd64-windows.2"
```

## 1) Backend

```bash
cd backend
cp .env.example .env        # then edit .env with your Smartcar credentials
./gradlew run               # Windows: .\gradlew.bat run
```

`.env` (gitignored — never commit it):

```
SMARTCAR_CLIENT_ID=...
SMARTCAR_CLIENT_SECRET=...
PORT=8080
SC_UNIT_SYSTEM=metric
SC_VEHICLE_MODE=simulated   # simulated | live | all
```

The backend listens on `http://0.0.0.0:8080`. Quick check:

```bash
curl http://localhost:8080/health
curl http://localhost:8080/api/vehicles
```

### Backend endpoints

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/vehicles` | Vehicles connected to your app |
| GET | `/api/vehicles/{id}` | Basic attributes |
| GET | `/api/vehicles/{id}/state` | Aggregated live signals |
| POST | `/api/vehicles/{id}/lock` | Lock doors |
| POST | `/api/vehicles/{id}/unlock` | Unlock doors |
| POST | `/api/vehicles/{id}/charge/start` | Start charging |
| POST | `/api/vehicles/{id}/charge/stop` | Stop charging |
| POST | `/api/vehicles/{id}/charge/limit` | Body `{"percent":80}` (50–100) |

## 2) Android app

Edit `android/local.properties` (gitignored):

```
sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
BACKEND_BASE_URL=http://10.0.2.2:8080
# Optional — enables in-app Smartcar Connect (add a vehicle):
# SMARTCAR_CLIENT_ID=...
# SMARTCAR_REDIRECT_URI=sc<clientId>://oauth
# APP_API_KEY=...          # must match the backend (required for live/all mode)
# SMARTCAR_MODE=live        # "live" (real cars, default) or "simulated"
```

- **Emulator** reaches your PC's localhost at `http://10.0.2.2:8080`.
- **Physical device** on the same Wi-Fi uses your PC's LAN IP, e.g. `http://192.168.1.20:8080`.
  (The backend binds `0.0.0.0`; only **debug** builds allow plain HTTP. Release builds need HTTPS.)

Build / run:

```bash
cd android
./gradlew :app:assembleDebug          # APK at app/build/outputs/apk/debug/
# or open the android/ folder in Android Studio and Run.
```

The **Backend URL** is also editable at runtime in the app's **Settings** tab.

## 3) Testing with the Simulator

1. In the Smartcar Dashboard → **Simulator**, create/keep a Simulated **BEV** vehicle (it is
   auto-connected to your app).
2. Start the backend, open the app → it lists the simulated car in the **Garage**.
3. Open the vehicle → read battery/range/odometer/location; try **Lock/Unlock** and **Start/Stop
   charge**; set a **charge limit**.
4. Change a signal in the Dashboard's **Vehicle state** tab and **Publish**, then pull-to-refresh /
   reopen in the app to see it update. Simulated vehicles have no rate limits or command latency.

> Tip: validate the raw Smartcar calls first with the official Postman collection and your
> credentials — handy for confirming the exact v3 request/response against your account.

## 4) Deploy the backend online (Render) and test a real car

### How Smartcar reaches a car

There is no direct hardware link. Commands travel
`app → this backend (holds the secret) → Smartcar API v3 → carmaker's cloud → the car's built-in modem → door locks`.
The owner connects the car once through **Smartcar Connect** by signing in with their **carmaker
account** and allowing *Lock or unlock* (`control_security`). The car needs an active
connected-services plan (e.g. Toyota Remote Connect, Honda Remote Access) and should already
lock/unlock from the brand's own app. Check support at
<https://smartcar.com/product/compatible-vehicles>.

### Deploy

1. Push this repo to a **private** GitHub repo (`.env` and `local.properties` are gitignored).
2. Render → **New → Blueprint** → pick the repo. It reads [render.yaml](render.yaml) and asks for:
   - `SMARTCAR_CLIENT_ID`, `SMARTCAR_CLIENT_SECRET`: from the Smartcar Dashboard.
   - `APP_API_KEY`: a long random string (e.g. `openssl rand -hex 32`). The server refuses to
     start in `live`/`all` mode without it, and every `/api` call must send it as `X-App-Key`.
3. After the deploy, check `https://<service>.onrender.com/health` → `{"status":"ok"}`.
   The free tier sleeps after 15 min idle, so the first request takes ~30–50 s (the app waits up to 2 min).

### Point the app at it

In `android/local.properties`:

```
BACKEND_BASE_URL=https://<service>.onrender.com
APP_API_KEY=<same value as on Render>
SMARTCAR_CLIENT_ID=<client id>
SMARTCAR_MODE=live          # or "simulated"
```

In the Smartcar Dashboard, register the redirect URI `sc<clientId>://oauth` and enable the
*Lock or unlock* permission. Rebuild and install. Then **Connect → Launch Smartcar Connect →**
sign in with the carmaker account. The car appears in the Garage with a **LIVE** tag, and
**Lock/Unlock** acts on the real car. If the make is unsupported you get a clear "doesn't support
this command" message; a 430 means your Smartcar plan's vehicle/request limit was reached.

## Responsive design

The UI adapts via `WindowSizeClass`:
- **Compact (phone):** bottom navigation bar, single pane; a selected vehicle opens full-screen.
- **Medium (large phone / small tablet / foldable):** navigation rail.
- **Expanded (tablet / unfolded / desktop window):** navigation rail + **two-pane** garage list and
  vehicle detail side-by-side. Vehicle cards use an adaptive grid.

## REA skill (`.claude/skills/reverse-engineer-anything/`)

The REA ("Reverse Engineer Anything") skill is installed here as a project skill for your own,
authorized reverse-engineering work. Installing the skill only supplies instructions; to register
the REA **MCP server** and analysis engines, run `npx rea-agents setup` (requires Node ≥ 24.22.1 or
22.23.4) and select Claude Code, then restart. This skill is **not** used by the SmartGarage app.

## Security notes

- The Smartcar **client secret lives only in `backend/.env`** (gitignored). Never put it in the app.
- Application tokens are short-lived (1 h) and cached/refreshed by the backend.
- The hosted backend requires the `X-App-Key` header (`APP_API_KEY`) on every `/api` call and runs behind Render's HTTPS. The key is built into the APK, so it stops strangers but is not per-user auth; add real user accounts before sharing the app.
