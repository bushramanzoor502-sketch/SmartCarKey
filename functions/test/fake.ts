import { initializeApp } from "firebase-admin/app";
import { getFirestore } from "firebase-admin/firestore";
import type { Settings } from "../src/config";
import { Garage } from "../src/garage";
import { AppToken, SmartcarV3, TokenStore } from "../src/smartcar";

export const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });
export const memoryTokens = (): TokenStore & { value: AppToken | null } => ({ value: null, async get() { return this.value; }, async set(t) { this.value = t; } });

/** Each test file gets its own project in the emulator, so files can run side by side. */
export function testDb(name: string) {
  if (!process.env.FIRESTORE_EMULATOR_HOST) throw new Error("Run through `npm test`: these tests need the Firestore emulator.");
  return getFirestore(initializeApp({ projectId: `demo-${name}` }, name));
}

export const SETTINGS: Settings = {
  clientId: "cid", clientSecret: "secret", managementToken: "mgmt", connectClientId: "connect-cid",
  redirectUri: "scconnect-cid://exchange", mode: "simulated", unitSystem: "metric",
};

export const execution = (status: string, extra: object = {}) =>
  ({ data: { id: "exec_1", attributes: { commandType: "security-lock", status: { value: status, ...extra } } } });

/** A pretend Smartcar. It proves our own logic, not that the real Smartcar integration works. */
export class FakeSmartcar {
  connections: { externalId: string | null; vehicleId: string; id?: string; user?: string; mode?: string; permissions?: string[] }[] = [];
  deleted: string[] = [];
  commands: string[] = [];
  locked = true;
  reply: "sync" | "pending" | "ignore" | "expired" | "lost" = "sync";
  onConnections: () => void = () => {};
  onCommand: () => Promise<void> = async () => {};

  http = (async (input: string, init: RequestInit = {}) => {
    const u = new URL(input);
    const p = u.pathname;
    if (p.endsWith("/token")) return json({ access_token: "t", expires_in: 3600 });
    if (init.method === "DELETE") {
      const id = p.split("/").pop()!;
      this.deleted.push(id);
      this.connections = this.connections.filter((c) => (c.id ?? `conn-${c.vehicleId}`) !== id);
      return new Response(null, { status: 204 });
    }
    if (p.endsWith("/connections")) {
      this.onConnections();
      const ext = u.searchParams.get("filter[user.externalId]");
      const user = u.searchParams.get("filter[userId]");
      return json({
        data: this.connections.filter((c) => (!ext || c.externalId === ext) && (!user || (c.user ?? "scu") === user)).map((c) => ({
          id: c.id ?? `conn-${c.vehicleId}`,
          attributes: {
            permissions: c.permissions ?? ["read_security", "control_security", "control_charge"],
            vehicle: { make: "TESLA", model: "Model Y", year: 2023, mode: c.mode ?? "simulated", powertrainType: "BEV" },
            user: { id: c.user ?? "scu", externalId: c.externalId }, status: { name: "ACTIVE" },
          },
          relationships: { vehicle: { data: { id: c.vehicleId } }, user: { data: { id: c.user ?? "scu" } } },
        })), links: {},
      });
    }
    if (p.endsWith("/signals")) {
      const s = (code: string, body: object) => ({ id: code, attributes: { code, body, status: { value: "SUCCESS" } } });
      return json({ data: [
        s("closure-islocked", { value: this.locked }), s("tractionbattery-stateofcharge", { value: 77 }),
        s("closure-windows", { values: [{ row: 0, column: 0, isOpen: true }] }),
        { id: "internalcombustionengine-fuellevel", attributes: { code: "internalcombustionengine-fuellevel", status: { value: "UNAVAILABLE" } } },
      ] });
    }
    if (p.includes("/commands/")) {
      this.commands.push(p);
      await this.onCommand();
      if (this.reply === "lost") throw new TypeError("fetch failed");
      if (this.reply === "pending") return json(execution("PENDING"), 202);
      if (this.reply === "expired") return json(execution("EXPIRED"));
      if (this.reply === "sync") this.locked = p.endsWith("/lock");
      return json(execution("SUCCESS"));
    }
    if (p.includes("/command-executions/")) { this.locked = true; return json(execution("SUCCESS")); }
    return json({}, 404);
  }) as unknown as typeof fetch;
}

export function setup(db: ReturnType<typeof testDb>, settings: Partial<Settings> = {}, now?: () => number) {
  const sc = new FakeSmartcar();
  const api = new SmartcarV3("cid", "secret", memoryTokens(), sc.http, now, "https://sc.test/v3", "https://iam.test/token");
  return { sc, garage: new Garage({ db, api, settings: { ...SETTINGS, ...settings }, now, retryDelayMs: 0 }) };
}
let n = 0;
export const newId = (p: string) => `${p}${Date.now().toString(36)}${n++}`;

export async function connected(garage: Garage, sc: FakeSmartcar, uid = newId("u"), vehicleId = newId("veh")) {
  const s = await garage.connectSession(uid, "a@example.com", null, null);
  sc.connections.push({ externalId: s.externalId, vehicleId });
  const cars = await garage.linkVehicle(uid, s.state, null);
  return { uid, vehicleId, cars };
}
