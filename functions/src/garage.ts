import { randomBytes } from "node:crypto";
import { FieldValue, Firestore, Timestamp } from "firebase-admin/firestore";
import * as logger from "firebase-functions/logger";
import { isMakeCode, isSupportedCountry } from "./compat";
import type { Settings } from "./config";
import { ApiError } from "./errors";
import type { CommandResult, ConnectSessionDto, VehicleState, VehicleSummary } from "./models";
import { bool, Command, COMMANDS, Json, num, ScExecution, ScSignals, SmartcarError, SmartcarV3 } from "./smartcar";

const SCOPES = [
  "read_vehicle_info", "read_vin", "read_odometer", "read_location", "read_battery", "read_charge",
  "read_fuel", "read_tires", "read_security", "control_security", "control_charge",
];
const SESSION_MS = 10 * 60_000;
/** Longer than a command function may run (120 s), so a lock can't end under a running command. */
const LOCK_MS = 150_000;
const CONNECT_LOOKUPS = 4;

/** users/{uid}/vehicles/{vehicleId}. `scUserId` is Smartcar's own user id for the connection; it never reaches the app. */
interface Link {
  vehicleId: string; scUserId: string; connectionId: string; permissions: string[];
  make: string | null; model: string | null; year: number | null; powertrainType: string | null; mode: string | null;
}

export interface GarageDeps { db: Firestore; api: SmartcarV3; settings: Settings; now?: () => number; retryDelayMs?: number }

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));
const token = (bytes: number) => randomBytes(bytes).toString("base64url");

/** Ids become document paths, so only plain ones are accepted. */
export function plainId(v: unknown, what: string): string {
  if (typeof v === "string" && /^[A-Za-z0-9][A-Za-z0-9_-]{0,199}$/.test(v)) return v;
  throw new ApiError(400, "invalid_request", `Invalid ${what}.`);
}

/** Everything SmartGarage does with Smartcar, scoped to one user account. */
export class Garage {
  private readonly db: Firestore;
  private readonly api: SmartcarV3;
  private readonly cfg: Settings;
  private readonly now: () => number;
  private readonly retryDelayMs: number;

  constructor(d: GarageDeps) {
    this.db = d.db; this.api = d.api; this.cfg = d.settings;
    this.now = d.now ?? Date.now; this.retryDelayMs = d.retryDelayMs ?? 1_000;
  }

  private user(uid: string) { return this.db.doc(`users/${uid}`); }
  private link(uid: string, vehicleId: string) { return this.user(uid).collection("vehicles").doc(vehicleId); }
  /** Lets the webhook find the owners of a car. Keyed per user, because two accounts may link the same car. */
  private owner(uid: string, vehicleId: string) { return this.db.doc(`connections/${uid}_${vehicleId}`); }

  // ---- Connect ----

  /** A single-use Connect session, optionally opening on one brand's login and with a supported country selected. */
  async connectSession(uid: string, email: string | null, makeIn: unknown, countryIn: unknown): Promise<ConnectSessionDto> {
    const make = typeof makeIn === "string" && makeIn.trim() ? makeIn.trim().toUpperCase() : null;
    if (make && !isMakeCode(make)) throw new ApiError(400, "invalid_make", "Unknown car brand.");
    const c = typeof countryIn === "string" ? countryIn.trim().toUpperCase() : "";
    const country = isSupportedCountry(c) ? c : null;
    if (!this.cfg.connectClientId || !this.cfg.clientId || !this.cfg.clientSecret) {
      throw new ApiError(503, "smartcar_connect_not_configured", "Connecting cars isn't set up on the server yet.");
    }
    const state = token(32).replace(/^[-_]/, "s"); // plainId needs a letter or digit first
    const externalId = `ext.${token(24)}`; // Smartcar allows [A-Za-z0-9._-], up to 100 characters
    const expiresAt = this.now() + SESSION_MS;
    const user = this.user(uid);
    await this.db.runTransaction(async (t) => {
      const known = (await t.get(user)).exists;
      t.set(user, { email, lastUpdated: FieldValue.serverTimestamp(), ...(known ? {} : { createdAt: FieldValue.serverTimestamp() }) }, { merge: true });
      t.set(this.db.doc(`connectSessions/${state}`), { uid, externalId, make, country, expiresAt: Timestamp.fromMillis(expiresAt) });
    });
    return { state, externalId, clientId: this.cfg.connectClientId, redirectUri: this.cfg.redirectUri, mode: this.cfg.mode, scopes: SCOPES, expiresAt, make, country };
  }

  /** Uses up the session, then links exactly the cars Smartcar itself reports for its externalId. */
  async linkVehicle(uid: string, stateIn: unknown, error: unknown): Promise<VehicleSummary[]> {
    const ref = this.db.doc(`connectSessions/${plainId(stateIn, "state")}`);
    const externalId = await this.db.runTransaction(async (t) => {
      const s = (await t.get(ref)).data() as { uid: string; externalId: string; expiresAt: Timestamp } | undefined;
      if (!s || s.uid !== uid) return null; // another user's session is left alone
      t.delete(ref);
      return s.expiresAt.toMillis() < this.now() ? null : s.externalId;
    });
    if (!externalId) throw new ApiError(400, "invalid_state", "This connection attempt expired or isn't valid. Start Connect again.");
    if (error != null) throw connectError(String(error));

    let found = await this.api.connections({ externalId });
    for (let i = 1; !found.length && i < CONNECT_LOOKUPS; i++) { // a new connection can take a moment to appear
      await sleep(this.retryDelayMs);
      found = await this.api.connections({ externalId });
    }
    // Simulator only: cars made in the Dashboard carry no externalId. Never done for live cars.
    if (!found.length && this.cfg.mode === "simulated") found = (await this.api.connections()).filter((c) => c.mode === "simulated");
    if (!found.length) {
      throw new ApiError(404, "no_vehicles", "Smartcar didn't report a connected vehicle. Make sure you finished the brand login and allowed access, then try again.");
    }

    const before = new Map((await this.links(uid)).map((l) => [l.vehicleId, l.connectionId]));
    const batch = this.db.batch();
    for (const c of found) {
      const link: Link = {
        vehicleId: c.vehicleId, scUserId: c.userId, connectionId: c.id, permissions: c.permissions,
        make: c.make, model: c.model, year: c.year, powertrainType: c.powertrainType, mode: c.mode,
      };
      batch.set(this.link(uid, c.vehicleId), { ...link, linkedAt: FieldValue.serverTimestamp(), lastUpdated: FieldValue.serverTimestamp() });
      batch.set(this.owner(uid, c.vehicleId), { uid, vehicleId: c.vehicleId, scUserId: c.userId });
    }
    batch.set(this.user(uid), { vehicleIds: FieldValue.arrayUnion(...found.map((c) => c.vehicleId)), lastUpdated: FieldValue.serverTimestamp() }, { merge: true });
    await batch.commit();

    // Reconnecting a car makes a new connection. The old one would otherwise keep its access with nothing pointing to it.
    const current = new Set(found.map((c) => c.id));
    const replaced = new Set(found.map((c) => before.get(c.vehicleId)).filter((id): id is string => !!id && !current.has(id)));
    await Promise.all([...replaced].map((id) => this.revokeQuietly(id)));
    logger.info("smartcar_connected", { vehicles: found.length });
    return this.vehicles(uid);
  }

  // ---- Cars ----

  private async links(uid: string): Promise<Link[]> {
    return (await this.user(uid).collection("vehicles").get()).docs.map((d) => d.data() as Link);
  }

  private async owned(uid: string, vehicleId: unknown): Promise<Link> {
    const l = (await this.link(uid, plainId(vehicleId, "vehicle")).get()).data() as Link | undefined;
    if (!l) throw new ApiError(404, "vehicle_not_found", "Vehicle not found.");
    return l;
  }

  /** The account's cars. One whose access was revoked at Smartcar shows DISCONNECTED. */
  async vehicles(uid: string): Promise<VehicleSummary[]> {
    const links = await this.links(uid);
    const status = new Map<string, string>();
    await Promise.all([...new Set(links.map((l) => l.scUserId))].map(async (userId) => {
      try {
        for (const c of await this.api.connections({ userId })) status.set(c.vehicleId, c.status ?? "ACTIVE");
      } catch {
        for (const l of links) if (l.scUserId === userId) status.set(l.vehicleId, "UNKNOWN");
      }
    }));
    return links.map((l) => ({
      id: l.vehicleId, userId: "", make: l.make, model: l.model, year: l.year, powertrainType: l.powertrainType, mode: l.mode,
      status: status.get(l.vehicleId) ?? "DISCONNECTED",
    }));
  }

  async state(uid: string, vehicleId: unknown): Promise<VehicleState> {
    const l = await this.owned(uid, vehicleId);
    return mapState(l, await this.api.signals(l.vehicleId, l.scUserId, this.cfg.unitSystem));
  }

  /** Revokes the Smartcar connection, then forgets the car. */
  async disconnect(uid: string, vehicleId: unknown): Promise<void> {
    const l = await this.owned(uid, vehicleId);
    await this.api.deleteConnection(l.connectionId);
    const batch = this.db.batch();
    batch.delete(this.link(uid, l.vehicleId));
    batch.delete(this.owner(uid, l.vehicleId));
    batch.set(this.user(uid), { vehicleIds: FieldValue.arrayRemove(l.vehicleId), lastUpdated: FieldValue.serverTimestamp() }, { merge: true });
    await batch.commit();
  }

  /** For account deletion: revokes every connection the account made. */
  async revokeAll(uid: string): Promise<void> {
    await Promise.all([...new Set((await this.links(uid)).map((l) => l.connectionId))].map((id) => this.revokeQuietly(id)));
  }

  private async revokeQuietly(connectionId: string) {
    try { await this.api.deleteConnection(connectionId); } catch (e) {
      logger.error("smartcar_revoke_failed", { connectionId, name: (e as Error).name });
    }
  }

  // ---- Commands ----

  /**
   * One command at a time per car: repeated taps are refused, never queued or resent. SUCCESS is followed
   * by a read-back, so `confirmed` is true only when the car shows it. EXPIRED is never a success.
   */
  async command(uid: string, vehicleId: unknown, commandIn: unknown, percentIn: unknown): Promise<CommandResult> {
    if (typeof commandIn !== "string" || !Object.hasOwn(COMMANDS, commandIn)) throw new ApiError(400, "invalid_request", "Unknown command.");
    const cmd = commandIn as Command;
    const l = await this.owned(uid, vehicleId);
    if (!l.permissions.includes(COMMANDS[cmd].permission)) {
      throw new ApiError(403, "permission_missing", "This vehicle's owner didn't grant that in Smartcar Connect. Reconnect the vehicle to grant it.");
    }
    let percent: number | null = null;
    if (cmd === "CHARGE_LIMIT") {
      if (typeof percentIn !== "number" || !Number.isInteger(percentIn) || percentIn < 50 || percentIn > 100) {
        throw new ApiError(400, "invalid_request", "Charge limit must be between 50 and 100 %.");
      }
      percent = percentIn;
    }
    const unlock = await this.lock(l.vehicleId);
    try {
      let exec: ScExecution;
      try {
        exec = await this.api.command(l.vehicleId, l.scUserId, cmd, percent);
      } catch (e) {
        // No answer isn't a failure: the car may still do it. The app shows "timeout" as unknown.
        if (e instanceof SmartcarError && e.kind === "NETWORK") throw new ApiError(504, "timeout", "Smartcar didn't answer in time. Check the car before trying again.");
        throw e;
      }
      const [result] = await Promise.all([this.result(l, cmd, exec), this.saveCommand(uid, l.vehicleId, cmd, exec, true)]);
      return result;
    } finally {
      await unlock();
    }
  }

  async execution(uid: string, vehicleId: unknown, executionId: unknown): Promise<CommandResult> {
    const id = plainId(executionId, "command");
    const [l, row] = await Promise.all([this.owned(uid, vehicleId), this.user(uid).collection("commands").doc(id).get()]);
    const saved = row.data() as { vehicleId: string; type: Command } | undefined;
    if (!saved || saved.vehicleId !== l.vehicleId) throw new ApiError(404, "command_not_found", "Command not found.");
    const exec = await this.api.execution(id);
    const [result] = await Promise.all([this.result(l, saved.type, exec), this.saveCommand(uid, l.vehicleId, saved.type, { ...exec, id }, false)]);
    return result;
  }

  /** The command has already gone to the car, so trouble saving it must not look like a failed command. */
  private async saveCommand(uid: string, vehicleId: string, type: Command, exec: ScExecution, created: boolean) {
    try {
      await this.user(uid).collection("commands").doc(plainId(exec.id, "command")).set({
        vehicleId, type, executionId: exec.id, status: exec.status, updatedAt: FieldValue.serverTimestamp(),
        ...(created ? { createdAt: FieldValue.serverTimestamp() } : {}),
      }, { merge: true });
    } catch (e) {
      logger.error("command_save_failed", { name: (e as Error).name });
    }
  }

  private async lock(vehicleId: string): Promise<() => Promise<void>> {
    const ref = this.db.doc(`locks/${vehicleId}`);
    const holder = token(12);
    await this.db.runTransaction(async (t) => {
      const held = (await t.get(ref)).data() as { expiresAt: Timestamp } | undefined;
      if (held && held.expiresAt.toMillis() > this.now()) throw new ApiError(409, "command_in_progress", "A command is already running on this vehicle.");
      t.set(ref, { holder, expiresAt: Timestamp.fromMillis(this.now() + LOCK_MS) });
    });
    return async () => {
      try {
        await this.db.runTransaction(async (t) => { if ((await t.get(ref)).get("holder") === holder) t.delete(ref); });
      } catch (e) {
        logger.warn("lock_release_failed", { name: (e as Error).name }); // it expires by itself
      }
    };
  }

  private async result(l: Link, cmd: Command, exec: ScExecution): Promise<CommandResult> {
    const confirmed = exec.status === "SUCCESS" ? await this.readBack(l, cmd) : null;
    let message: string;
    switch (exec.status) {
      case "SUCCESS":
        message = confirmed === true ? "Done. The vehicle confirms it."
          : confirmed === false ? "Smartcar reported success, but the vehicle doesn't show it yet."
          : "Smartcar reported success. The vehicle didn't report its state to confirm it.";
        break;
      case "PENDING": message = "Sent. Waiting for the vehicle to respond."; break;
      case "EXPIRED": message = "No result from the vehicle in time. Check it before trying again."; break;
      default: message = exec.errorDetail ?? "The vehicle didn't complete the command.";
    }
    return { status: exec.status, commandType: exec.commandType ?? COMMANDS[cmd].type, executionId: exec.id, message, confirmed };
  }

  /** Reads the signal that shows the command's effect. Null when the car doesn't report it. */
  private async readBack(l: Link, cmd: Command): Promise<boolean | null> {
    if (cmd === "CHARGE_LIMIT") return null;
    let s: ScSignals;
    try { s = await this.api.signals(l.vehicleId, l.scUserId, this.cfg.unitSystem); } catch { return null; }
    const v = s.bool(cmd === "LOCK" || cmd === "UNLOCK" ? "closure-islocked" : "charge-ischarging");
    return v == null ? null : cmd === "LOCK" || cmd === "CHARGE_START" ? v : !v;
  }
}

function connectError(error: string): ApiError {
  switch (error) {
    case "access_denied": case "user_cancelled": case "user_exited": case "returned_to_application":
      return new ApiError(400, "connect_cancelled", "Connect was cancelled. Nothing was shared.");
    case "vehicle_incompatible": case "no_vehicles":
      return new ApiError(422, "vehicle_incompatible", "This vehicle isn't compatible with Smartcar.");
    case "invalid_subscription":
      return new ApiError(402, "subscription_required", "The vehicle's connected-services subscription isn't active.");
    default: return new ApiError(502, "connect_failed", "Smartcar couldn't connect the vehicle. Try again.");
  }
}

/** What the app may offer for this car, from the owner's grants and the car's powertrain. */
function capabilities(l: Link): string[] {
  const out: string[] = [];
  if (l.permissions.includes("control_security")) out.push("LOCK", "UNLOCK");
  if (["BEV", "PHEV"].includes(l.powertrainType?.toUpperCase() ?? "") && l.permissions.includes("control_charge")) out.push("CHARGE_START", "CHARGE_STOP", "CHARGE_LIMIT");
  return out;
}

function mapState(l: Link, s: ScSignals): VehicleState {
  const loc = s.body("location-preciselocation");
  const limits = s.body("charge-chargelimits");
  return {
    id: l.vehicleId, userId: "", make: l.make, model: l.model, year: l.year, powertrainType: l.powertrainType,
    vin: s.str("vehicleidentification-vin"),
    isLocked: s.bool("closure-islocked"),
    batteryPercent: s.num("tractionbattery-stateofcharge"),
    rangeKm: s.num("tractionbattery-range"),
    isCharging: s.bool("charge-ischarging"),
    chargeStatus: s.str("charge-detailedchargingstatus"),
    isPluggedIn: s.bool("charge-ischargingcableconnected"),
    chargeLimitPercent: num(limits, "activeLimit") ?? num(limits, "value"),
    odometerKm: s.num("odometer-traveleddistance"),
    fuelPercent: s.num("internalcombustionengine-fuellevel"),
    latitude: num(loc, "latitude"), longitude: num(loc, "longitude"),
    tires: s.array("wheel-tires", "values", "tires").map((t) => ({ position: label(t, "tire").replace(/ tire$/, ""), pressureKpa: num(t, "tirePressure") })),
    doors: s.array("closure-doors", "doors", "values").map((d) => ({ position: label(d, "door"), isOpen: bool(d, "isOpen"), isLocked: bool(d, "isLocked") })),
    windows: s.array("closure-windows", "windows", "values").map((w) => ({ position: label(w, "window"), isOpen: bool(w, "isOpen") })),
    frontTrunkOpen: s.bool("closure-fronttrunk", "isOpen"),
    rearTrunkOpen: s.bool("closure-reartrunk", "isOpen") ?? s.bool("closure-tailgate", "isOpen"),
    sunroofOpen: s.bool("closure-sunroof", "isOpen"),
    unavailable: s.unavailable.filter((c) => !c.startsWith("closure-")),
    capabilities: capabilities(l),
  };
}

function label(o: Json, noun: string): string {
  const p = [["Front", "Rear", "Third-row"][num(o, "row") ?? -1], ["Left", "Right", "Center"][num(o, "column") ?? -1]].filter(Boolean).join(" ");
  return p ? `${p} ${noun}` : noun[0].toUpperCase() + noun.slice(1);
}
