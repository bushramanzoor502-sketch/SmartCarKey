// Whole backend in the emulators: real HTTP, Auth ID tokens and Firestore, with a pretend Smartcar.
// Run with `npm run e2e`.
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import { createServer } from "node:http";

const FN = "http://127.0.0.1:5001/demo-smartgarage/us-central1";
const AUTH = "http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts";
const sc = { externalId: null, locked: true, connected: false };

const server = createServer((req, res) => {
  const u = new URL(req.url, "http://x");
  const p = u.pathname;
  const send = (o, s = 200) => { res.writeHead(s, { "Content-Type": "application/json" }); res.end(o ? JSON.stringify(o) : undefined); };
  if (p === "/token") return send({ access_token: "t", expires_in: 3600 });
  assert.equal(req.headers.authorization, "Bearer t");
  if (req.method === "DELETE") { sc.connected = false; return send(null, 204); }
  if (p.endsWith("/connections")) {
    const ext = u.searchParams.get("filter[user.externalId]");
    return send({ data: sc.connected && (!ext || ext === sc.externalId) ? [{
      id: "conn1", attributes: { permissions: ["control_security"], vehicle: { make: "TESLA", mode: "simulated", powertrainType: "BEV" }, user: { id: "scu" }, status: { name: "ACTIVE" } },
      relationships: { vehicle: { data: { id: "veh1" } } },
    }] : [], links: {} });
  }
  if (p.endsWith("/signals")) return send({ data: [{ attributes: { code: "closure-islocked", body: { value: sc.locked }, status: { value: "SUCCESS" } } }] });
  if (p.includes("/commands/")) {
    sc.locked = p.endsWith("/lock");
    return send({ data: { id: "exec1", attributes: { commandType: "x", status: { value: "SUCCESS" } } } });
  }
  return send({}, 404);
}).listen(9911);

const account = async (action, body) => {
  const r = await fetch(`${AUTH}:${action}?key=x`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ returnSecureToken: true, ...body }) });
  return r.json();
};
const call = async (name, data, idToken) => {
  const r = await fetch(`${FN}/${name}`, { method: "POST", headers: { "Content-Type": "application/json", ...(idToken ? { Authorization: `Bearer ${idToken}` } : {}) }, body: JSON.stringify({ data: data ?? null }) });
  const o = await r.json();
  return o.error ? { error: o.error.details?.code ?? o.error.status } : o.result;
};
const webhook = async (body, key) => {
  const raw = JSON.stringify(body);
  return fetch(`${FN}/smartcarWebhook`, { method: "POST", headers: { "Content-Type": "application/json", "SC-Signature": createHmac("sha256", key).update(raw).digest("hex") }, body: raw });
};

try {
  const a = await account("signUp", { email: "a@example.com", password: "password-a" });
  const b = await account("signUp", { email: "b@example.com", password: "password-b" });
  const t = a.idToken;
  assert.ok(t && b.idToken);

  assert.equal((await call("countries")).length, 33);
  for (const f of ["createConnectSession", "linkVehicle", "listVehicles", "getVehicle", "sendCommand", "getExecution", "disconnect", "deleteAccount", "registerDevice", "unregisterDevice"]) {
    assert.deepEqual(await call(f, {}), { error: "session_expired" }, f);
  }

  const s = await call("createConnectSession", { make: "TESLA", country: "US" }, t);
  assert.equal(s.clientId, "connect-cid");
  assert.equal(s.redirectUri, "scconnect-cid://exchange");
  sc.externalId = s.externalId; sc.connected = true;
  assert.deepEqual((await call("linkVehicle", { state: s.state, error: null }, t)).map((v) => [v.id, v.status]), [["veh1", "ACTIVE"]]);
  assert.deepEqual(await call("linkVehicle", { state: s.state }, t), { error: "invalid_state" });

  assert.equal((await call("getVehicle", { vehicleId: "veh1" }, t)).isLocked, true);
  const r = await call("sendCommand", { vehicleId: "veh1", command: "UNLOCK", percent: null }, t);
  assert.deepEqual([r.status, r.confirmed, sc.locked], ["SUCCESS", true, false]);
  assert.equal((await call("listVehicles", {}, b.idToken)).length, 0);
  assert.deepEqual(await call("sendCommand", { vehicleId: "veh1", command: "LOCK" }, b.idToken), { error: "vehicle_not_found" });
  assert.equal(sc.locked, false);

  const verify = { eventType: "VERIFY", data: { challenge: "c" } };
  assert.equal((await webhook(verify, "wrong")).status, 401);
  assert.equal((await (await webhook(verify, "mgmt")).json()).challenge, createHmac("sha256", "mgmt").update("c").digest("hex"));
  assert.equal((await webhook({ eventType: "VEHICLE_STATE", data: { vehicle: { id: "veh1" }, user: { id: "scu" } } }, "mgmt")).status, 200);

  assert.deepEqual(await call("disconnect", { vehicleId: "veh1" }, t), {});
  assert.equal(sc.connected, false);
  assert.deepEqual(await call("listVehicles", {}, t), []);

  assert.deepEqual(await call("deleteAccount", {}, t), {});
  assert.ok((await account("signInWithPassword", { email: "a@example.com", password: "password-a" })).error);
  assert.ok((await account("signInWithPassword", { email: "b@example.com", password: "password-b" })).idToken);
  console.log("E2E PASSED");
} catch (e) {
  console.error("E2E FAILED", e);
  process.exitCode = 1;
} finally {
  server.close(); server.closeAllConnections();
}
