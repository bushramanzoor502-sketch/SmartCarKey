import { defineSecret, defineString } from "firebase-functions/params";

export const REGION = "us-central1";

export const clientSecret = defineSecret("SMARTCAR_CLIENT_SECRET");
export const managementToken = defineSecret("SMARTCAR_MANAGEMENT_TOKEN");

const clientId = defineString("SMARTCAR_CLIENT_ID", { default: "" });
const connectClientId = defineString("SMARTCAR_CONNECT_CLIENT_ID", { default: "" });
const redirectUri = defineString("SMARTCAR_REDIRECT_URI", { default: "" });
const mode = defineString("SMARTCAR_MODE", { default: "simulated" });
const unitSystem = defineString("SC_UNIT_SYSTEM", { default: "metric" });

/** What the two secrets hold until the real Smartcar values are set. */
export const PLACEHOLDER = "not-configured";
const real = (v: string | undefined) => (v && v.trim() && v.trim() !== PLACEHOLDER ? v.trim() : "");

/** Read when functions load, because it is part of how they are declared. */
export const enforceAppCheck = process.env.ENFORCE_APP_CHECK === "true";

export interface Settings {
  clientId: string;
  clientSecret: string;
  managementToken: string;
  connectClientId: string;
  redirectUri: string;
  mode: "live" | "simulated";
  unitSystem: string;
}

export function settings(): Settings {
  const connect = connectClientId.value().trim();
  return {
    clientId: clientId.value().trim(),
    clientSecret: real(process.env.SMARTCAR_CLIENT_SECRET),
    managementToken: real(process.env.SMARTCAR_MANAGEMENT_TOKEN),
    connectClientId: connect,
    redirectUri: redirectUri.value().trim() || (connect ? `sc${connect}://exchange` : ""),
    mode: mode.value().trim().toLowerCase() === "live" ? "live" : "simulated",
    unitSystem: unitSystem.value().trim().toLowerCase() || "metric",
  };
}
