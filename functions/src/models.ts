/** The JSON the app reads (data/remote/Dto.kt). Field names must stay the same on both sides. */

export interface VehicleSummary {
  id: string;
  /** Always "": Smartcar's user id never reaches the app. */
  userId: "";
  make: string | null;
  model: string | null;
  year: number | null;
  powertrainType: string | null;
  mode: string | null;
  status: string | null;
}

export interface TireReading { position: string; pressureKpa: number | null }
export interface DoorState { position: string; isOpen: boolean | null; isLocked: boolean | null }
export interface WindowState { position: string; isOpen: boolean | null }

export interface VehicleState {
  id: string;
  userId: "";
  make: string | null;
  model: string | null;
  year: number | null;
  powertrainType: string | null;
  vin: string | null;
  isLocked: boolean | null;
  batteryPercent: number | null;
  rangeKm: number | null;
  isCharging: boolean | null;
  chargeStatus: string | null;
  isPluggedIn: boolean | null;
  chargeLimitPercent: number | null;
  odometerKm: number | null;
  fuelPercent: number | null;
  latitude: number | null;
  longitude: number | null;
  tires: TireReading[];
  doors: DoorState[];
  windows: WindowState[];
  frontTrunkOpen: boolean | null;
  rearTrunkOpen: boolean | null;
  sunroofOpen: boolean | null;
  unavailable: string[];
  capabilities: string[];
}

export interface CommandResult {
  status: string;
  commandType: string | null;
  executionId: string | null;
  message: string | null;
  /** After SUCCESS: true when the car's state confirms it, false when it doesn't, null when not reported. */
  confirmed: boolean | null;
}

export interface ConnectSessionDto {
  state: string;
  externalId: string;
  clientId: string;
  redirectUri: string;
  mode: string;
  scopes: string[];
  expiresAt: number;
  make: string | null;
  country: string | null;
}

export interface BrandDto {
  code: string;
  name: string;
  lockUnlock: boolean;
  charging: boolean;
  modelCount: number;
  powertrains: string[];
}
export interface BrandsResponse { region: string; source: "smartcar" | "bundled"; brands: BrandDto[] }
export interface CountryDto { code: string; name: string; region: string }
