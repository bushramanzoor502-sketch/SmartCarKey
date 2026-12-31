import { FunctionsErrorCode, HttpsError } from "firebase-functions/v2/https";
import { SmartcarError } from "./smartcar";

/** A clean error for the app: an HTTP-like status, a stable code and a message for the user. */
export class ApiError extends Error {
  constructor(readonly status: number, readonly code: string, message: string, readonly retryAfter: number | null = null) {
    super(message);
  }
}

/** Smartcar's typed errors as user-safe app errors. Raw details are not forwarded. */
export function fromSmartcar(e: SmartcarError): ApiError {
  switch (e.kind) {
    case "RATE_LIMITED":
      return new ApiError(429, "rate_limited", `Too many requests to the vehicle. Try again${e.retryAfter != null ? ` in ${e.retryAfter} s.` : " shortly."}`, e.retryAfter);
    case "IN_PROGRESS": return new ApiError(409, "command_in_progress", "Another command is still running on this vehicle.");
    case "NOT_CAPABLE": return new ApiError(501, "not_capable", "This vehicle doesn't support that through Smartcar.");
    case "PERMISSION":
    case "NOT_FOUND": return new ApiError(403, "access_revoked", "Smartcar access to this vehicle was revoked or expired. Connect it again.");
    case "ACCOUNT":
    case "BILLING": return new ApiError(402, "subscription_required", "The vehicle's connected-services account needs attention.");
    case "VEHICLE_STATE":
      return e.code === "ASLEEP" || e.code === "UNREACHABLE"
        ? new ApiError(409, "vehicle_unreachable", "The vehicle can't be reached right now.")
        : new ApiError(409, "vehicle_state", e.suggestedUserMessage ?? "The vehicle can't do that in its current state.");
    case "VALIDATION": return new ApiError(400, "invalid_request", "Smartcar rejected the request.");
    case "AUTHENTICATION": return new ApiError(502, "server_credentials", "The server's Smartcar credentials were rejected.");
    case "NETWORK": return new ApiError(504, "smartcar_unreachable", "Smartcar can't be reached right now.");
    default: return new ApiError(502, "smartcar_unavailable", "Smartcar is unavailable right now.");
  }
}

const CODES: Record<number, FunctionsErrorCode> = {
  400: "invalid-argument", 401: "unauthenticated", 402: "failed-precondition", 403: "permission-denied", 404: "not-found",
  409: "failed-precondition", 422: "failed-precondition", 429: "resource-exhausted", 501: "unimplemented",
};

/** The app reads `details.code` and `details.status`, so its messages don't depend on Firebase's own codes. */
export function toHttps(e: unknown): HttpsError {
  if (e instanceof HttpsError) return e;
  const a = e instanceof SmartcarError ? fromSmartcar(e) : e;
  if (a instanceof ApiError) {
    return new HttpsError(CODES[a.status] ?? "unavailable", a.message, { code: a.code, status: a.status, retryAfter: a.retryAfter });
  }
  return new HttpsError("internal", "The server has a problem right now. Try again in a few minutes.", { code: "internal", status: 500, retryAfter: null });
}
