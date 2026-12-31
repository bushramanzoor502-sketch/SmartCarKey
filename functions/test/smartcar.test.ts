import { execution, json, memoryTokens } from "./fake";
import { hmacHex, signatureValid, SmartcarError, SmartcarV3 } from "../src/smartcar";

type Call = { url: URL; init: RequestInit & { headers: Record<string, string> } };
function client(handler: (c: Call, n: number) => Response | Promise<Response>, tokens = memoryTokens(), clock = { t: 1_000_000 }) {
  const calls: Call[] = [];
  const state = { tokenCalls: 0, calls, clock, tokens };
  const http = (async (url: string, init: Call["init"]) => {
    if (url.endsWith("/token")) return json({ access_token: `tok${++state.tokenCalls}`, expires_in: 3600 });
    const c = { url: new URL(url), init };
    calls.push(c);
    return handler(c, calls.length);
  }) as unknown as typeof fetch;
  return { api: new SmartcarV3("cid", "secret", tokens, http, () => clock.t, "https://sc.test/v3", "https://iam.test/token"), ...state, state };
}
const kindOf = async (p: Promise<unknown>) => p.then(() => "none", (e: SmartcarError) => e.kind);

test("connections are paginated, filtered and carry permissions", async () => {
  const conn = (id: string, v: string) => ({
    id, attributes: { permissions: ["control_security"], user: { id: "u1", externalId: "ext.abc" }, vehicle: { year: 2023 } }, relationships: { vehicle: { data: { id: v } } },
  });
  const { api, calls, state } = client((c) => c.url.searchParams.get("page[number]") === "1"
    ? json({ data: [conn("c1", "v1")], links: { next: "x" } }) : json({ data: [conn("c2", "v2")], links: {} }));
  const list = await api.connections({ externalId: "ext.abc" });
  expect(list.map((c) => [c.vehicleId, c.userId, c.year, c.permissions])).toEqual([["v1", "u1", 2023, ["control_security"]], ["v2", "u1", 2023, ["control_security"]]]);
  expect(calls[0].url.searchParams.get("filter[user.externalId]")).toBe("ext.abc");
  expect(calls[0].init.headers.Authorization).toBe("Bearer tok1");
  expect(state.tokenCalls).toBe(1);
});

test("signals that weren't read stay empty", async () => {
  const { api, calls } = client(() => json({ data: [
    { attributes: { code: "closure-islocked", body: { value: true }, status: { value: "SUCCESS" } } },
    { attributes: { code: "closure-sunroof", body: { isOpen: true }, status: { value: "UNAVAILABLE" } } },
  ] }));
  const s = await api.signals("v1", "u1");
  expect(calls[0].init.headers["sc-user-id"]).toBe("u1");
  expect(s.bool("closure-islocked")).toBe(true);
  expect(s.bool("closure-sunroof", "isOpen")).toBeNull();
  expect(s.unavailable).toEqual(["closure-sunroof"]);
});

test("a command waits for the result; 202 is PENDING", async () => {
  const { api, calls } = client((_, n) => (n === 1 ? json(execution("SUCCESS")) : json(execution("PENDING"), 202)));
  expect((await api.command("v1", "u1", "LOCK")).status).toBe("SUCCESS");
  expect(calls[0].url.pathname).toBe("/v3/vehicles/v1/commands/security/lock");
  expect(calls[0].init.headers.Prefer).toBe("wait=25");
  expect((await api.command("v1", "u1", "LOCK")).status).toBe("PENDING");
});

test("charge limit sends the documented body and checks its range", async () => {
  const { api, calls } = client(() => json(execution("SUCCESS")));
  await api.command("v1", "u1", "CHARGE_LIMIT", 80);
  expect(calls[0].init.body).toBe('{"data":{"attributes":{"percent":80}}}');
  await expect(api.command("v1", "u1", "CHARGE_LIMIT", 30)).rejects.toThrow(RangeError);
  expect(calls).toHaveLength(1);
});

test("errors are typed, with retry-after on 429", async () => {
  const err = (status: number, type: string, code: string, h = {}) => json({ errors: [{ type, code }] }, status, h);
  const replies = [err(429, "RATE_LIMIT", "VEHICLE", { "retry-after": "42" }), err(409, "VEHICLE_STATE", "OPERATION_IN_PROGRESS"),
    err(501, "COMPATIBILITY", "VEHICLE_NOT_CAPABLE"), err(403, "PERMISSION", "X")];
  const { api, calls } = client((_, n) => replies[n - 1]);
  const first = await api.command("v1", "u1", "UNLOCK").catch((e) => e);
  expect([first.kind, first.retryAfter]).toEqual(["RATE_LIMITED", 42]);
  expect(await kindOf(api.command("v1", "u1", "UNLOCK"))).toBe("IN_PROGRESS");
  expect(await kindOf(api.command("v1", "u1", "UNLOCK"))).toBe("NOT_CAPABLE");
  expect(await kindOf(api.signals("v1", "u1"))).toBe("PERMISSION");
  expect(calls).toHaveLength(4); // nothing was resent
});

test("the token is renewed 60 s early and shared through the store", async () => {
  const c = client(() => json({ data: [] }));
  await c.api.signals("v", "u");
  c.clock.t += 3_539_000;
  await c.api.signals("v", "u");
  expect(c.state.tokenCalls).toBe(1);
  c.clock.t += 2_000;
  await c.api.signals("v", "u");
  expect(c.state.tokenCalls).toBe(2);
  const other = client(() => json({ data: [] }), c.tokens, c.clock); // another function instance
  await other.api.signals("v", "u");
  expect(other.state.tokenCalls).toBe(0);
});

test("a 401 renews the token once and repeats once", async () => {
  const ok = client((_, n) => (n === 1 ? json({}, 401) : json({ data: [] })));
  await ok.api.signals("v", "u");
  expect(ok.calls.map((x) => x.init.headers.Authorization)).toEqual(["Bearer tok1", "Bearer tok2"]);
  const bad = client(() => json({}, 401));
  expect(await kindOf(bad.api.signals("v", "u"))).toBe("AUTHENTICATION");
  expect(bad.calls).toHaveLength(2);
});

test("no answer is NETWORK, not a result", async () => {
  const { api } = client(() => { throw new TypeError("fetch failed"); });
  expect(await kindOf(api.command("v1", "u1", "LOCK"))).toBe("NETWORK");
});

test("SC-Signature", () => {
  const body = Buffer.from('{"a":1}');
  const good = hmacHex("mgmt", body);
  expect(signatureValid("mgmt", body, good)).toBe(true);
  expect(signatureValid("mgmt", Buffer.from('{"a":2}'), good)).toBe(false);
  expect(signatureValid("other", body, good)).toBe(false);
  expect(signatureValid("mgmt", body, "abc")).toBe(false);
  expect(signatureValid("mgmt", body, undefined)).toBe(false);
});
