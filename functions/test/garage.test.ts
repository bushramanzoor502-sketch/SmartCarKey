import { deleteAccount } from "../src/account";
import { brands } from "../src/compat";
import { connected, json, newId, setup, testDb } from "./fake";

const db = testDb("garage");
const code = (p: Promise<unknown>) => p.then(() => "none", (e) => e.code);

test("Connect says so when the server has no Smartcar keys", async () => {
  for (const s of [{ connectClientId: "" }, { clientSecret: "" }, { clientId: "" }]) {
    expect(await code(setup(db, s).garage.connectSession("u", null, null, null))).toBe("smartcar_connect_not_configured");
  }
});

test("Connect carries the brand and only supported countries", async () => {
  const { garage } = setup(db);
  expect(await garage.connectSession("u", null, "tesla", "de")).toMatchObject({ make: "TESLA", country: "DE", clientId: "connect-cid", mode: "simulated" });
  expect((await garage.connectSession("u", null, null, "PK")).country).toBeNull();
  expect(await code(garage.connectSession("u", null, "no such!", null))).toBe("invalid_make");
});

test("connecting links Smartcar's own list, for this account only", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId, cars } = await connected(garage, sc);
  expect(cars).toEqual([expect.objectContaining({ id: vehicleId, userId: "", status: "ACTIVE", make: "TESLA" })]);
  expect((await db.doc(`users/${uid}`).get()).data()).toMatchObject({ vehicleIds: [vehicleId], email: "a@example.com" });
  expect(await garage.vehicles("someone-else")).toEqual([]);
  expect(await code(garage.state("someone-else", vehicleId))).toBe("vehicle_not_found");
  expect(await code(garage.command("someone-else", vehicleId, "UNLOCK", null))).toBe("vehicle_not_found");
  expect(await code(garage.disconnect("someone-else", vehicleId))).toBe("vehicle_not_found");
  expect(sc.commands).toEqual([]);
});

test("a Connect state works once, only for its user, and expires", async () => {
  let t = Date.now();
  const { garage, sc } = setup(db, {}, () => t);
  const s = await garage.connectSession("u1", null, null, null);
  sc.connections.push({ externalId: s.externalId, vehicleId: newId("v") });
  expect(await code(garage.linkVehicle("u2", s.state, null))).toBe("invalid_state");
  expect(await garage.linkVehicle("u1", s.state, null)).toHaveLength(1);
  expect(await code(garage.linkVehicle("u1", s.state, null))).toBe("invalid_state");
  const late = await garage.connectSession("u1", null, null, null);
  t += 11 * 60_000;
  expect(await code(garage.linkVehicle("u1", late.state, null))).toBe("invalid_state");
  expect(await code(garage.linkVehicle("u1", "../users/u1", null))).toBe("invalid_request");
  const cancelled = await garage.connectSession("u1", null, null, null);
  expect(await code(garage.linkVehicle("u1", cancelled.state, "user_cancelled"))).toBe("connect_cancelled");
});

test("a connection that shows up late is still linked", async () => {
  const { garage, sc } = setup(db, { mode: "live" });
  const uid = newId("u");
  const s = await garage.connectSession(uid, null, null, null);
  let n = 0;
  sc.onConnections = () => { if (++n === 3) sc.connections.push({ externalId: s.externalId, vehicleId: "late", mode: "live" }); };
  expect((await garage.linkVehicle(uid, s.state, null)).map((v) => v.id)).toEqual(["late"]);
});

test("the simulated fallback never links live cars, and live mode has no fallback", async () => {
  const sim = setup(db);
  sim.sc.connections = [{ externalId: null, vehicleId: "simcar" }, { externalId: null, vehicleId: "livecar", mode: "live" }];
  const uid = newId("u");
  const s = await sim.garage.connectSession(uid, null, null, null);
  expect((await sim.garage.linkVehicle(uid, s.state, null)).map((v) => v.id)).toEqual(["simcar"]);
  const live = setup(db, { mode: "live" });
  live.sc.connections = sim.sc.connections;
  const l = await live.garage.connectSession(uid, null, null, null);
  expect(await code(live.garage.linkVehicle(uid, l.state, null))).toBe("no_vehicles");
});

test("reconnecting a car revokes its old connection", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  const s = await garage.connectSession(uid, null, null, null);
  sc.connections.push({ externalId: s.externalId, vehicleId, id: "conn-new" });
  expect(await garage.linkVehicle(uid, s.state, null)).toHaveLength(1);
  expect(sc.deleted).toEqual([`conn-${vehicleId}`]);
});

test("state maps signals and leaves unread ones empty", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  const s = await garage.state(uid, vehicleId);
  expect(s).toMatchObject({ isLocked: true, batteryPercent: 77, fuelPercent: null, windows: [{ position: "Front Left window", isOpen: true }] });
  expect(s.unavailable).toEqual(["internalcombustionengine-fuellevel"]);
  expect(s.capabilities).toEqual(["LOCK", "UNLOCK", "CHARGE_START", "CHARGE_STOP", "CHARGE_LIMIT"]);
});

test("success is confirmed by reading the car, never assumed", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  expect(await garage.command(uid, vehicleId, "UNLOCK", null)).toMatchObject({ status: "SUCCESS", confirmed: true });
  sc.reply = "ignore";
  expect(await garage.command(uid, vehicleId, "LOCK", null)).toMatchObject({ status: "SUCCESS", confirmed: false });
  sc.reply = "expired";
  expect(await garage.command(uid, vehicleId, "LOCK", null)).toMatchObject({ status: "EXPIRED", confirmed: null });
  sc.reply = "lost";
  expect(await code(garage.command(uid, vehicleId, "LOCK", null))).toBe("timeout");
  expect(sc.commands).toHaveLength(4); // never resent
});

test("a pending command is followed by its execution id, by its owner only", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  sc.reply = "pending";
  const r = await garage.command(uid, vehicleId, "LOCK", null);
  expect(r).toMatchObject({ status: "PENDING", executionId: "exec_1", confirmed: null });
  expect(await garage.execution(uid, vehicleId, "exec_1")).toMatchObject({ status: "SUCCESS", confirmed: true });
  expect(await code(garage.execution(uid, vehicleId, "exec_2"))).toBe("command_not_found");
  const other = await connected(garage, sc);
  expect(await code(garage.execution(other.uid, other.vehicleId, "exec_1"))).toBe("command_not_found");
});

test("one command at a time per car", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  let second = "";
  sc.onCommand = async () => { sc.onCommand = async () => {}; second = await code(garage.command(uid, vehicleId, "UNLOCK", null)); };
  await garage.command(uid, vehicleId, "LOCK", null);
  expect(second).toBe("command_in_progress");
  expect(sc.commands).toHaveLength(1);
  expect(await garage.command(uid, vehicleId, "UNLOCK", null)).toMatchObject({ status: "SUCCESS" }); // released
});

test("bad commands and missing permissions never reach Smartcar", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  expect(await code(garage.command(uid, vehicleId, "toString", null))).toBe("invalid_request");
  expect(await code(garage.command(uid, vehicleId, "CHARGE_LIMIT", 101))).toBe("invalid_request");
  await db.doc(`users/${uid}/vehicles/${vehicleId}`).update({ permissions: ["read_security"] });
  expect(await code(garage.command(uid, vehicleId, "UNLOCK", null))).toBe("permission_missing");
  expect(sc.commands).toEqual([]);
});

test("disconnect revokes and forgets the car", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  await garage.disconnect(uid, vehicleId);
  expect(sc.deleted).toEqual([`conn-${vehicleId}`]);
  expect(await garage.vehicles(uid)).toEqual([]);
  expect((await db.doc(`users/${uid}`).get()).get("vehicleIds")).toEqual([]);
  expect((await db.doc(`connections/${uid}_${vehicleId}`).get()).exists).toBe(false);
});

test("deleting an account needs a fresh sign-in, then removes everything", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  await garage.command(uid, vehicleId, "LOCK", null);
  const deleted: string[] = [];
  const auth = { deleteUser: async (id: string) => { deleted.push(id); } };
  const now = Date.now();
  expect(await code(deleteAccount(db, auth, garage, uid, now / 1000 - 301, now))).toBe("recent_login_required");
  expect(sc.deleted).toEqual([]);
  await deleteAccount(db, auth, garage, uid, now / 1000 - 10, now);
  expect(sc.deleted).toEqual([`conn-${vehicleId}`]);
  expect(deleted).toEqual([uid]);
  const left = await Promise.all([db.collection("connections").where("uid", "==", uid).get(), db.collection(`users/${uid}/vehicles`).get(), db.collection(`users/${uid}/commands`).get()]);
  expect(left.map((s) => s.size)).toEqual([0, 0, 0]);
  expect((await db.doc(`users/${uid}`).get()).exists).toBe(false);
});

test("brands are folded per make, cached for a day, with a bundled fallback", async () => {
  const cap = (capability: string, type = "command") => ({ type, capability });
  let calls = 0;
  const http = (async () => { calls++; return json({ data: [
    { id: "TESLA-Model 3-BEV", attributes: { make: "Tesla", powertrainType: "BEV", capabilities: [cap("closure-lock"), cap("charge-start")] } },
    { id: "TESLA-Model Y-BEV", attributes: { make: "Tesla", powertrainType: "BEV", capabilities: [] } },
    { id: "MERCEDES_BENZ-EQS-BEV", attributes: { make: "Mercedes-Benz", powertrainType: "BEV", capabilities: [cap("closure-doors", "signal")] } },
  ] }); }) as unknown as typeof fetch;
  const down = (async () => new Response("down", { status: 503 })) as unknown as typeof fetch;
  await db.doc("compatCache/US").delete();
  const r = await brands(db, "us", http);
  expect(r).toEqual({ region: "US", source: "smartcar", brands: [
    { code: "MERCEDES_BENZ", name: "Mercedes-Benz", lockUnlock: false, charging: false, modelCount: 1, powertrains: ["BEV"] },
    { code: "TESLA", name: "Tesla", lockUnlock: true, charging: true, modelCount: 2, powertrains: ["BEV"] },
  ] });
  await brands(db, "US", http);
  expect(calls).toBe(1);
  expect((await brands(db, "US", down, Date.now() + 25 * 3_600_000)).brands).toHaveLength(2);
  const b = await brands(db, "CA", down);
  expect(b.source).toBe("bundled");
  expect(b.brands.length).toBeGreaterThan(5);
  expect(await code(brands(db, "MOON", http))).toBe("invalid_region");
});
