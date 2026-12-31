import type { Firestore } from "firebase-admin/firestore";
import { FieldValue } from "firebase-admin/firestore";
import type { PushData } from "./push";
import { hmacHex, Json, obj, signatureValid, str } from "./smartcar";

export interface WebhookReply { status: number; body?: { challenge: string } }

/**
 * Smartcar webhooks: every request, VERIFY included, must carry a valid SC-Signature. A changed car
 * becomes a push to its owners, whose apps then read the fresh state themselves. Smartcar has no
 * webhook for command results, and retries anything that isn't a 2xx within 15 s.
 */
export async function handleWebhook(
  db: Firestore, secret: string, rawBody: Buffer, signature: string | undefined, push: (uid: string, data: PushData) => Promise<void>,
): Promise<WebhookReply> {
  if (!secret) return { status: 404 };
  if (!signatureValid(secret, rawBody, signature)) return { status: 401 };
  let event: Json | null = null;
  try { event = JSON.parse(rawBody.toString("utf8")) as Json; } catch { /* reported below */ }
  if (!event || typeof event !== "object") return { status: 400 };
  const data = obj(event, "data");
  const type = str(event, "eventType");
  if (type === "VERIFY") {
    const challenge = str(data, "challenge");
    return challenge ? { status: 200, body: { challenge: hmacHex(secret, challenge) } } : { status: 400 };
  }
  const vehicleId = str(obj(data, "vehicle"), "id");
  const scUserId = str(obj(data, "user"), "id");
  if (type !== "VEHICLE_STATE" || !vehicleId || !scUserId) return { status: 200 };
  const owners = await db.collection("connections").where("vehicleId", "==", vehicleId).where("scUserId", "==", scUserId).get();
  await Promise.all(owners.docs.map(async (d) => {
    const uid = d.get("uid") as string;
    // update, not set: a car disconnected meanwhile must not come back.
    await db.doc(`users/${uid}/vehicles/${vehicleId}`).update({ lastUpdated: FieldValue.serverTimestamp() }).catch(() => undefined);
    await push(uid, { type: "vehicle_state", vehicleId });
  }));
  return { status: 200 };
}
