import type { Auth } from "firebase-admin/auth";
import type { Firestore } from "firebase-admin/firestore";
import { ApiError } from "./errors";
import type { Garage } from "./garage";

const RECENT_S = 5 * 60;

/** Deletes the account for good: Smartcar access first, then its data, then the sign-in itself. */
export async function deleteAccount(db: Firestore, auth: Pick<Auth, "deleteUser">, garage: Garage, uid: string, authTime: number, now = Date.now()): Promise<void> {
  if (now / 1000 - authTime > RECENT_S) throw new ApiError(401, "recent_login_required", "Enter your password again to delete your account.");
  await garage.revokeAll(uid);
  const [owners, sessions] = await Promise.all(["connections", "connectSessions"].map((c) => db.collection(c).where("uid", "==", uid).get()));
  await Promise.all([...owners.docs, ...sessions.docs].map((d) => d.ref.delete()));
  await db.recursiveDelete(db.doc(`users/${uid}`));
  await auth.deleteUser(uid);
}
