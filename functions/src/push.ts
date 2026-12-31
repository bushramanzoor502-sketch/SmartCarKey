import { FieldValue, Firestore } from "firebase-admin/firestore";
import type { Messaging } from "firebase-admin/messaging";
import * as logger from "firebase-functions/logger";
import { ApiError } from "./errors";

const DEAD = new Set(["messaging/registration-token-not-registered", "messaging/invalid-registration-token"]);

function pushToken(v: unknown): string {
  if (typeof v === "string" && v.length > 0 && v.length <= 4096) return v;
  throw new ApiError(400, "invalid_request", "Invalid push token.");
}

/** A phone belongs to the account signed in on it, so its token leaves any other account. */
export async function registerDevice(db: Firestore, uid: string, tokenIn: unknown): Promise<void> {
  const token = pushToken(tokenIn);
  const others = await db.collection("users").where("fcmTokens", "array-contains", token).get();
  const batch = db.batch();
  for (const d of others.docs) if (d.id !== uid) batch.update(d.ref, { fcmTokens: FieldValue.arrayRemove(token) });
  batch.set(db.doc(`users/${uid}`), { fcmTokens: FieldValue.arrayUnion(token) }, { merge: true });
  await batch.commit();
}

export async function unregisterDevice(db: Firestore, uid: string, tokenIn: unknown): Promise<void> {
  await db.doc(`users/${uid}`).set({ fcmTokens: FieldValue.arrayRemove(pushToken(tokenIn)) }, { merge: true });
}

/** Data only: what happened and to which car. No VIN, location or readings leave the server this way. */
export type PushData = { type: "vehicle_state"; vehicleId: string };

export async function sendToUser(db: Firestore, messaging: Pick<Messaging, "sendEachForMulticast">, uid: string, data: PushData): Promise<void> {
  const ref = db.doc(`users/${uid}`);
  const tokens: string[] = (await ref.get()).get("fcmTokens") ?? [];
  const dead: string[] = [];
  for (let i = 0; i < tokens.length; i += 500) { // FCM's limit per call
    const part = tokens.slice(i, i + 500);
    const r = await messaging.sendEachForMulticast({ tokens: part, data, android: { priority: "high" } });
    r.responses.forEach((x, n) => { if (x.error && DEAD.has(x.error.code)) dead.push(part[n]); });
    if (r.failureCount) logger.warn("push_failed", { failed: r.failureCount, codes: r.responses.flatMap((x) => (x.error ? [x.error.code] : [])) });
  }
  if (dead.length) await ref.update({ fcmTokens: FieldValue.arrayRemove(...dead) });
}
