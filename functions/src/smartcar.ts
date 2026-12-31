import { createHmac, timingSafeEqual } from "node:crypto";
import * as logger from "firebase-functions/logger";

/*
 * Smartcar Vehicle API v3 client (https://smartcar.com/docs/api-reference/intro).
 *
 * - Auth: one application token (client_credentials), shared by all users. The user is the `sc-user-id` header.
 * - Commands: 200 = final execution, 202 = PENDING (follow GET /command-executions/{id}).
 *   EXPIRED = outcome unknown, never success.
 * Never logs tokens, Smartcar user ids or VINs.
 */

export type Json = { [k: string]: unknown };
export const obj = (o: Json | null | undefined, k: string): Json | null => {
  const v = o?.[k];
  return v && typeof v === "object" && !Array.isArray(v) ? (v as Json) : null;
};
export const arr = (o: Json | null | undefined, k: string): Json[] => {
  const v = o?.[k];
  return Array.isArray(v) ? v.filter((x): x is Json => !!x && typeof x === "object" && !Array.isArray(x)) : [];
};
export const str = (o: Json | null | undefined, k: string): string | null => {
  const v = o?.[k];
  return typeof v === "string" ? v : typeof v === "number" ? String(v) : null;
};
export const num = (o: Json | null | undefined, k: string): number | null => {
  const v = o?.[k];
  if (typeof v === "number") return Number.isFinite(v) ? v : null;
  return typeof v === "string" && v.trim() && Number.isFinite(Number(v)) ? Number(v) : null;
};
export const bool = (o: Json | null | undefined, k: string): boolean | null => {
  const v = o?.[k];
  return typeof v === "boolean" ? v : null;
};

export type ErrorKind =
  | "AUTHENTICATION" | "PERMISSION" | "NOT_CAPABLE" | "IN_PROGRESS" | "VEHICLE_STATE" | "ACCOUNT" | "BILLING"
  | "RATE_LIMITED" | "NOT_FOUND" | "VALIDATION" | "NETWORK" | "UPSTREAM";

/** A Smartcar API failure, typed by the documented error `type` / `code`. Status -1 means no answer. */
export class SmartcarError extends Error {
  constructor(
    readonly status: number, readonly type: string | null, readonly code: string | null, readonly detail: string | null,
    readonly retryAfter: number | null = null, readonly suggestedUserMessage: string | null = null,
  ) {
    super(`Smartcar ${status} ${type ?? ""}/${code ?? ""}`);
  }

  get kind(): ErrorKind {
    const { status, type, code } = this;
    if (status === 429 || type === "RATE_LIMIT") return "RATE_LIMITED";
    if (type === "AUTHENTICATION" && status === 401) return "AUTHENTICATION";
    if (type === "PERMISSION" || status === 403) return "PERMISSION";
    if (type === "COMPATIBILITY" || code === "VEHICLE_NOT_CAPABLE" || code === "MAKE_NOT_COMPATIBLE") return "NOT_CAPABLE";
    if (code === "OPERATION_IN_PROGRESS") return "IN_PROGRESS";
    if (type === "VEHICLE_STATE") return "VEHICLE_STATE";
    if (type === "CONNECTED_SERVICES_ACCOUNT") return "ACCOUNT";
    if (type === "BILLING") return "BILLING";
    if (status === 404 || type === "RESOURCE_NOT_FOUND") return "NOT_FOUND";
    if (type === "VALIDATION" || status === 400) return "VALIDATION";
    return status === -1 ? "NETWORK" : "UPSTREAM";
  }
}

export interface ScConnection {
  id: string; vehicleId: string; userId: string; externalId: string | null; permissions: string[];
  make: string | null; model: string | null; year: number | null; powertrainType: string | null; mode: string | null; status: string | null;
}

export interface ScSignal { code: string; status: string | null; body: Json | null }

export class ScSignals {
  private readonly byCode: Map<string, ScSignal>;
  constructor(readonly all: ScSignal[]) { this.byCode = new Map(all.map((s) => [s.code, s])); }
  /** A signal's body only when it was read successfully; null means unavailable, never a made-up value. */
  body(code: string): Json | null {
    const s = this.byCode.get(code);
    return s && (s.status == null || s.status === "SUCCESS") ? s.body : null;
  }
  num(code: string, key = "value") { return num(this.body(code), key); }
  bool(code: string, key = "value") { return bool(this.body(code), key); }
  str(code: string, key = "value") { return str(this.body(code), key); }
  array(code: string, ...keys: string[]): Json[] {
    const b = this.body(code);
    const k = keys.find((x) => Array.isArray(b?.[x]));
    return k ? arr(b, k) : [];
  }
  get unavailable(): string[] { return this.all.filter((s) => s.status != null && s.status !== "SUCCESS").map((s) => s.code); }
}

/** The v3 commands the app uses. `permission` is the Connect scope each one needs. */
export const COMMANDS = {
  LOCK: { path: "commands/security/lock", type: "security-lock", permission: "control_security" },
  UNLOCK: { path: "commands/security/unlock", type: "security-unlock", permission: "control_security" },
  CHARGE_START: { path: "commands/charge/start", type: "charge-start", permission: "control_charge" },
  CHARGE_STOP: { path: "commands/charge/stop", type: "charge-stop", permission: "control_charge" },
  CHARGE_LIMIT: { path: "commands/charge/set-limit", type: "charge-set-limit", permission: "control_charge" },
} as const;
export type Command = keyof typeof COMMANDS;

/** `status` is PENDING, SUCCESS, FAILURE or EXPIRED. */
export interface ScExecution { id: string; commandType: string | null; status: string; errorCode: string | null; errorDetail: string | null }

export interface AppToken { accessToken: string; expiresAt: number }
/** Where the application token is shared between function instances. */
export interface TokenStore { get(): Promise<AppToken | null>; set(t: AppToken): Promise<void> }

const enc = encodeURIComponent;

export class SmartcarV3 {
  private token: AppToken | null = null;
  private renewing: Promise<string> | null = null;

  constructor(
    private readonly clientId: string,
    private readonly clientSecret: string,
    private readonly tokens: TokenStore,
    private readonly http: typeof fetch = (...a) => fetch(...a),
    private readonly now: () => number = Date.now,
    private readonly base = process.env.SMARTCAR_API_BASE || "https://vehicle.api.smartcar.com/v3",
    private readonly tokenUrl = process.env.SMARTCAR_TOKEN_URL || "https://iam.smartcar.com/oauth2/token",
  ) {}

  private fresh(t: AppToken | null): t is AppToken { return !!t && this.now() < t.expiresAt - 60_000; }

  /** The application token, renewed 60 s early. [rejected] is a token Smartcar just refused with a 401. */
  private async appToken(rejected?: string): Promise<string> {
    if (this.fresh(this.token) && this.token.accessToken !== rejected) return this.token.accessToken;
    this.renewing ??= this.renew(rejected).finally(() => { this.renewing = null; });
    return this.renewing;
  }

  private async renew(rejected?: string): Promise<string> {
    const stored = await this.tokens.get();
    if (this.fresh(stored) && stored.accessToken !== rejected) {
      this.token = stored;
      return stored.accessToken;
    }
    const r = await this.net(this.tokenUrl, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams({ grant_type: "client_credentials", client_id: this.clientId, client_secret: this.clientSecret }).toString(),
    }, 20_000);
    if (!r.ok) {
      logger.warn("smartcar_token_failed", { status: r.status });
      throw new SmartcarError(r.status === 401 ? 401 : 502, "AUTHENTICATION", "token_error", "Smartcar rejected the application credentials.");
    }
    const o = await this.json(r);
    const accessToken = str(o, "access_token");
    if (!accessToken) throw new SmartcarError(502, "SERVER", "bad_token_response", "No access_token");
    this.token = { accessToken, expiresAt: this.now() + (num(o, "expires_in") ?? 3600) * 1000 };
    await this.tokens.set(this.token);
    return accessToken;
  }

  private async net(url: string, init: RequestInit, timeoutMs = 60_000): Promise<Response> {
    try {
      return await this.http(url, { ...init, signal: AbortSignal.timeout(timeoutMs) });
    } catch (e) {
      logger.warn("smartcar_network_error", { name: (e as Error).name });
      throw new SmartcarError(-1, "NETWORK", "network_error", "Could not reach Smartcar.");
    }
  }

  private async json(r: Response): Promise<Json> {
    try {
      const v: unknown = await r.json();
      if (v && typeof v === "object") return v as Json;
    } catch { /* reported below */ }
    throw new SmartcarError(502, "SERVER", "bad_response", "Unexpected response from Smartcar.");
  }

  /** After a 401 the token is renewed once and the request repeated: a refused request never reached a car. */
  private async authed(path: string, init: { method?: string; headers?: Record<string, string>; body?: string } = {}): Promise<Response> {
    const send = (t: string) => this.net(`${this.base}/${path}`, { ...init, headers: { ...init.headers, Authorization: `Bearer ${t}` } });
    const t = await this.appToken();
    const first = await send(t);
    return first.status === 401 ? send(await this.appToken(t)) : first;
  }

  private async fail(r: Response, action: string): Promise<never> {
    let e: Json | null = null;
    try { e = arr((await r.json()) as Json, "errors")[0] ?? null; } catch { /* no readable body */ }
    const retry = Number(r.headers.get("retry-after") ?? NaN);
    const err = new SmartcarError(r.status, str(e, "type") ?? (r.status === 401 ? "AUTHENTICATION" : null), str(e, "code"),
      str(e, "detail") ?? str(e, "title"), Number.isFinite(retry) ? retry : null, str(e, "suggestedUserMessage"));
    logger.warn("smartcar_error", { action, status: err.status, type: err.type, code: err.code });
    throw err;
  }

  private async ok(r: Response, action: string): Promise<Json> { return r.ok ? this.json(r) : this.fail(r, action); }

  /** All connections matching the filters, following pagination. */
  async connections(filter: { userId?: string; externalId?: string; vehicleId?: string } = {}): Promise<ScConnection[]> {
    const out: ScConnection[] = [];
    for (let page = 1; page <= 50; page++) {
      const q = new URLSearchParams();
      if (filter.userId) q.set("filter[userId]", filter.userId);
      if (filter.externalId) q.set("filter[user.externalId]", filter.externalId);
      if (filter.vehicleId) q.set("filter[vehicleId]", filter.vehicleId);
      q.set("page[number]", String(page));
      q.set("page[size]", "50");
      const o = await this.ok(await this.authed(`connections?${q}`), "list_connections");
      const data = arr(o, "data");
      for (const c of data) { const p = parseConnection(c); if (p) out.push(p); }
      if (!data.length || !str(obj(o, "links"), "next")) break;
    }
    return out;
  }

  /** Revokes a connection. One that is already gone counts as done. */
  async deleteConnection(id: string): Promise<void> {
    const r = await this.authed(`connections/${enc(id)}`, { method: "DELETE" });
    if (!r.ok && r.status !== 404) await this.fail(r, "delete_connection");
  }

  async signals(vehicleId: string, userId: string, unitSystem = "metric"): Promise<ScSignals> {
    const r = await this.authed(`vehicles/${enc(vehicleId)}/signals`, { headers: { "sc-user-id": userId, "SC-Unit-System": unitSystem } });
    return new ScSignals(arr(await this.ok(r, "list_signals"), "data").flatMap((s) => {
      const a = obj(s, "attributes");
      const code = str(a, "code") ?? str(s, "id");
      return code ? [{ code, status: str(obj(a, "status"), "value"), body: obj(a, "body") }] : [];
    }));
  }

  /** Submits once. Final when it finished within [waitSeconds], otherwise PENDING (follow [execution]). */
  async command(vehicleId: string, userId: string, cmd: Command, percent: number | null = null, waitSeconds = 25): Promise<ScExecution> {
    const headers: Record<string, string> = { "sc-user-id": userId, Prefer: `wait=${waitSeconds}` };
    let body: string | undefined;
    if (cmd === "CHARGE_LIMIT") {
      if (percent == null || percent < 50 || percent > 100) throw new RangeError("percent must be 50..100");
      headers["Content-Type"] = "application/json";
      body = JSON.stringify({ data: { attributes: { percent } } });
    }
    const r = await this.authed(`vehicles/${enc(vehicleId)}/${COMMANDS[cmd].path}`, { method: "POST", headers, body });
    if (r.status !== 200 && r.status !== 202) return this.fail(r, COMMANDS[cmd].type);
    const e = parseExecution(await this.json(r));
    logger.info("smartcar_command", { type: COMMANDS[cmd].type, status: e.status, http: r.status });
    return e;
  }

  async execution(id: string): Promise<ScExecution> {
    return parseExecution(await this.ok(await this.authed(`command-executions/${enc(id)}`), "get_execution"));
  }
}

function parseConnection(c: Json): ScConnection | null {
  const a = obj(c, "attributes");
  const rel = obj(c, "relationships");
  const user = obj(a, "user");
  const v = obj(a, "vehicle");
  const id = str(c, "id");
  const vehicleId = str(obj(obj(rel, "vehicle"), "data"), "id");
  const userId = str(user, "id") ?? str(obj(obj(rel, "user"), "data"), "id");
  if (!id || !vehicleId || !userId) return null;
  const perms = a?.["permissions"];
  return {
    id, vehicleId, userId, externalId: str(user, "externalId"),
    permissions: Array.isArray(perms) ? perms.filter((p): p is string => typeof p === "string") : [],
    make: str(v, "make"), model: str(v, "model"), year: num(v, "year"), powertrainType: str(v, "powertrainType"), mode: str(v, "mode"),
    status: str(obj(a, "status"), "name"),
  };
}

function parseExecution(o: Json): ScExecution {
  const d = obj(o, "data");
  const a = obj(d, "attributes");
  const st = obj(a, "status");
  const status = str(st, "value");
  if (!status) throw new SmartcarError(502, "SERVER", "bad_response", "Execution without status");
  const err = obj(st, "error");
  return { id: str(d, "id") ?? "", commandType: str(a, "commandType"), status, errorCode: str(err, "code"), errorDetail: str(err, "detail") };
}

export const hmacHex = (secret: string, data: string | Buffer): string => createHmac("sha256", secret).update(data).digest("hex");

/** `SC-Signature`: HMAC-SHA256 (hex) of the raw body, keyed with the Application Management Token. */
export function signatureValid(secret: string, rawBody: Buffer, signature: string | undefined): boolean {
  if (!signature) return false;
  const expected = Buffer.from(hmacHex(secret, rawBody));
  const got = Buffer.from(signature.trim().toLowerCase());
  return expected.length === got.length && timingSafeEqual(expected, got);
}
