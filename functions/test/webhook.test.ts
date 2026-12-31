import { registerDevice, sendToUser, unregisterDevice } from "../src/push";
import { hmacHex } from "../src/smartcar";
import { handleWebhook } from "../src/webhook";
import { connected, setup, testDb } from "./fake";

const db = testDb("webhook");
const sent: [string, object][] = [];
const push = async (uid: string, data: object) => { sent.push([uid, data]); };
const call = (body: unknown, sign = "mgmt", secret = "mgmt") => {
  const raw = Buffer.from(typeof body === "string" ? body : JSON.stringify(body));
  return handleWebhook(db, secret, raw, sign ? hmacHex(sign, raw) : undefined, push);
};
beforeEach(() => { sent.length = 0; });

test("VERIFY is answered only when signed", async () => {
  const v = { eventType: "VERIFY", data: { challenge: "abc" } };
  expect(await call(v)).toEqual({ status: 200, body: { challenge: hmacHex("mgmt", "abc") } });
  expect(await call(v, "wrong")).toEqual({ status: 401 });
  expect(await call(v, "")).toEqual({ status: 401 });
  expect(await call(v, "mgmt", "")).toEqual({ status: 404 }); // no management token set
  expect(await call("not json")).toEqual({ status: 400 });
});

test("a car's event reaches its owner only, without readings", async () => {
  const { garage, sc } = setup(db);
  const { uid, vehicleId } = await connected(garage, sc);
  await connected(garage, sc);
  const event = (id: string, user: string) => ({ eventType: "VEHICLE_STATE", data: { vehicle: { id }, user: { id: user }, signals: [{ code: "location-preciselocation", body: { latitude: 1 } }] } });
  expect(await call(event(vehicleId, "scu"), "wrong")).toEqual({ status: 401 });
  expect(await call(event(vehicleId, "another-user"))).toEqual({ status: 200 });
  expect(await call({ eventType: "VEHICLE_ERROR", data: { vehicle: { id: vehicleId }, user: { id: "scu" } } })).toEqual({ status: 200 });
  expect(sent).toEqual([]);
  expect(await call(event(vehicleId, "scu"))).toEqual({ status: 200 });
  expect(sent).toEqual([[uid, { type: "vehicle_state", vehicleId }]]);
});

test("push tokens move with the phone, and dead ones are removed", async () => {
  const tokens = async (u: string) => (await db.doc(`users/${u}`).get()).get("fcmTokens");
  await registerDevice(db, "a", "phone");
  await registerDevice(db, "b", "phone");
  expect(await tokens("a")).toEqual([]);
  for (const t of ["dead", "busy"]) await registerDevice(db, "b", t);
  const fcm = { sendEachForMulticast: jest.fn(async (m: { tokens: string[] }) => ({
    successCount: 1, failureCount: 2, responses: m.tokens.map((t) => t === "phone" ? { success: true }
      : { success: false, error: { code: t === "dead" ? "messaging/registration-token-not-registered" : "messaging/server-unavailable" } }),
  })) };
  await sendToUser(db, fcm as never, "b", { type: "vehicle_state", vehicleId: "v" });
  expect(fcm.sendEachForMulticast).toHaveBeenCalledWith({ tokens: ["phone", "dead", "busy"], data: { type: "vehicle_state", vehicleId: "v" }, android: { priority: "high" } });
  expect(await tokens("b")).toEqual(["phone", "busy"]);
  await unregisterDevice(db, "b", "phone");
  expect(await tokens("b")).toEqual(["busy"]);
});
