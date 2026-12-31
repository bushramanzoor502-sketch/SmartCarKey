import { initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";
import { getMessaging } from "firebase-admin/messaging";
import * as logger from "firebase-functions/logger";
import { CallableRequest, onCall, onRequest } from "firebase-functions/v2/https";
import { deleteAccount as removeAccount } from "./account";
import { brands as loadBrands, COUNTRIES } from "./compat";
import { clientSecret, enforceAppCheck, managementToken, REGION, settings } from "./config";
import { ApiError, toHttps } from "./errors";
import { Garage } from "./garage";
import { AppToken, SmartcarError, SmartcarV3 } from "./smartcar";
import { registerDevice as addDevice, sendToUser, unregisterDevice as removeDevice } from "./push";
import { handleWebhook } from "./webhook";

initializeApp();
const db = getFirestore();
const MAX_INSTANCES = 10;

let garage: Garage | null = null;
/** One per instance. The Smartcar application token is shared by all instances through Firestore. */
function theGarage(): Garage {
  if (garage) return garage;
  const s = settings();
  const ref = db.doc("system/smartcarToken");
  const tokens = {
    get: async () => ((await ref.get()).data() as AppToken | undefined) ?? null,
    set: async (t: AppToken) => { await ref.set(t); },
  };
  return (garage = new Garage({ db, settings: s, api: new SmartcarV3(s.clientId, s.clientSecret, tokens) }));
}

type Data = Record<string, unknown>;
interface Caller { uid: string; email: string | null; authTime: number }

async function answer<T>(run: () => Promise<T>): Promise<T> {
  try { return await run(); } catch (e) {
    if (!(e instanceof ApiError) && !(e instanceof SmartcarError)) logger.error("unexpected_error", e);
    throw toHttps(e);
  }
}

const options = { region: REGION, enforceAppCheck, maxInstances: MAX_INSTANCES, timeoutSeconds: 120 };
const dataOf = (r: CallableRequest): Data => (r.data && typeof r.data === "object" ? (r.data as Data) : {});

/** For a signed-in account. `uid` always comes from the verified token, never from the request. */
const forUser = <T>(run: (c: Caller, d: Data) => Promise<T>, secrets: typeof clientSecret[] = []) =>
  onCall({ ...options, secrets }, (r) => answer(async () => {
    if (!r.auth) throw new ApiError(401, "session_expired", "Your session expired. Log in again.");
    return run({ uid: r.auth.uid, email: r.auth.token.email ?? null, authTime: r.auth.token.auth_time }, dataOf(r));
  }));
const withCar = <T>(run: (c: Caller, d: Data) => Promise<T>) => forUser(run, [clientSecret]);
/** Public catalog data, which the app shows before sign-in. */
const forAnyone = <T>(run: (d: Data) => Promise<T>) => onCall(options, (r) => answer(() => run(dataOf(r))));

export const createConnectSession = withCar((c, d) => theGarage().connectSession(c.uid, c.email, d.make, d.country));
export const linkVehicle = withCar((c, d) => theGarage().linkVehicle(c.uid, d.state, d.error));
export const listVehicles = withCar((c) => theGarage().vehicles(c.uid));
export const getVehicle = withCar((c, d) => theGarage().state(c.uid, d.vehicleId));
export const sendCommand = withCar((c, d) => theGarage().command(c.uid, d.vehicleId, d.command, d.percent));
export const getExecution = withCar((c, d) => theGarage().execution(c.uid, d.vehicleId, d.executionId));
export const disconnect = withCar(async (c, d) => { await theGarage().disconnect(c.uid, d.vehicleId); return {}; });
export const deleteAccount = withCar(async (c) => { await removeAccount(db, getAuth(), theGarage(), c.uid, c.authTime); return {}; });

export const registerDevice = forUser(async (c, d) => { await addDevice(db, c.uid, d.fcmToken); return {}; });
export const unregisterDevice = forUser(async (c, d) => { await removeDevice(db, c.uid, d.fcmToken); return {}; });

export const brands = forAnyone((d) => loadBrands(db, d.region));
export const countries = forAnyone(async () => COUNTRIES);

/** Open to the internet because Smartcar calls it. The SC-Signature check is its security. */
export const smartcarWebhook = onRequest({ region: REGION, secrets: [managementToken], maxInstances: MAX_INSTANCES }, async (req, res) => {
  if (req.method !== "POST") { res.status(405).end(); return; }
  try {
    const r = await handleWebhook(db, settings().managementToken, req.rawBody, req.get("SC-Signature"),
      (uid, data) => sendToUser(db, getMessaging(), uid, data));
    if (r.body) res.status(r.status).json(r.body); else res.status(r.status).end();
  } catch (e) {
    logger.error("webhook_failed", e);
    res.status(500).end(); // Smartcar tries again
  }
});
