import type { Firestore } from "firebase-admin/firestore";
import * as logger from "firebase-functions/logger";
import fallback from "./brands-fallback.json";
import { ApiError } from "./errors";
import type { BrandDto, BrandsResponse, CountryDto } from "./models";
import { arr, Json, obj, str } from "./smartcar";

const TTL_MS = 24 * 60 * 60_000;
const REGIONS = ["US", "CA", "EUROPE"];
const MAKE_CODE = /^[A-Z][A-Z0-9_]{1,30}$/;
export const isMakeCode = (s: string) => MAKE_CODE.test(s);

/** Countries Smartcar officially supports (smartcar.com/global), with the market their brand list comes from. */
export const COUNTRIES: CountryDto[] = [
  { code: "US", name: "United States", region: "US" }, { code: "CA", name: "Canada", region: "CA" },
  ...Object.entries({
    AT: "Austria", BE: "Belgium", BG: "Bulgaria", HR: "Croatia", CY: "Cyprus", CZ: "Czech Republic", DK: "Denmark", EE: "Estonia",
    FI: "Finland", FR: "France", DE: "Germany", GR: "Greece", HU: "Hungary", IS: "Iceland", IE: "Ireland", IT: "Italy", LV: "Latvia",
    LT: "Lithuania", LU: "Luxembourg", MT: "Malta", NL: "Netherlands", NO: "Norway", PL: "Poland", PT: "Portugal", RO: "Romania",
    SK: "Slovakia", SI: "Slovenia", ES: "Spain", SE: "Sweden", CH: "Switzerland", GB: "United Kingdom",
  }).map(([code, name]) => ({ code, name, region: "EUROPE" })),
];
export const isSupportedCountry = (code: string) => COUNTRIES.some((c) => c.code === code);

/**
 * Which brands Smartcar supports per market, from its public Compatibility API (no credentials), cached
 * for 24 h as Smartcar asks. If it can't be reached, a bundled snapshot is served.
 */
export async function brands(db: Firestore, regionInput: unknown, http: typeof fetch = fetch, now = Date.now()): Promise<BrandsResponse> {
  const region = String(regionInput ?? "US").toUpperCase();
  if (!REGIONS.includes(region)) throw new ApiError(400, "invalid_region", `Region must be one of ${REGIONS.join(", ")}.`);
  const ref = db.doc(`compatCache/${region}`);
  const cached = (await ref.get()).data() as { brands: BrandDto[]; fetchedAt: number } | undefined;
  if (cached && now - cached.fetchedAt < TTL_MS) return { region, source: "smartcar", brands: cached.brands };
  try {
    const live = await load(region, http);
    if (live.length) {
      await ref.set({ brands: live, fetchedAt: now });
      return { region, source: "smartcar", brands: live };
    }
  } catch (e) {
    logger.warn("compatibility_fetch_failed", { region, name: (e as Error).name });
  }
  if (cached) return { region, source: "smartcar", brands: cached.brands };
  return { region, source: "bundled", brands: (fallback as Record<string, BrandDto[]>)[region] ?? [] };
}

/** Folds model rows into one entry per make. The make code (e.g. MERCEDES_BENZ) is the id prefix, as Connect's `make` expects. */
async function load(region: string, http: typeof fetch): Promise<BrandDto[]> {
  const q = new URLSearchParams({ "filter[region]": region });
  const r = await http(`https://compatibility.api.smartcar.com/v3/compatible-vehicles?${q}`, { signal: AbortSignal.timeout(20_000) });
  if (!r.ok) throw new Error(`HTTP ${r.status}`);
  const byMake = new Map<string, BrandDto>();
  for (const row of arr((await r.json()) as Json, "data")) {
    const code = str(row, "id")?.split("-")[0] ?? "";
    const a = obj(row, "attributes");
    if (!a || !isMakeCode(code)) continue;
    let b = byMake.get(code);
    if (!b) byMake.set(code, (b = { code, name: str(a, "make") ?? code, lockUnlock: false, charging: false, modelCount: 0, powertrains: [] }));
    const commands = arr(a, "capabilities").filter((c) => str(c, "type") === "command").map((c) => str(c, "capability"));
    b.lockUnlock ||= commands.includes("closure-lock");
    b.charging ||= commands.includes("charge-start");
    b.modelCount++;
    const p = str(a, "powertrainType");
    if (p && !b.powertrains.includes(p)) b.powertrains = [...b.powertrains, p].sort();
  }
  return [...byMake.values()].sort((x, y) => x.name.toLowerCase().localeCompare(y.name.toLowerCase()));
}
