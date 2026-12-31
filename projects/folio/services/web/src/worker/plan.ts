// What each plan allows. Folio stays useful without Pro: anyone can make, share, review and search
// artifacts. Pro raises how many artifacts a person owns, how often they're saved and how large a
// version may be, and adds webhooks. The artifact's owner's plan counts, whoever makes the change (a member's agent editing
// your artifact uses your limits). Checked in service.ts, so the web, the iPhone app and every
// agent meet the same limits; the 402 says how to get Pro.
import { LIMITS } from "@folio/core";
import { proStatus, type ProStatus } from "./billing.ts";
import { PRO } from "./pro-config.ts";
import type { Db } from "./store.ts";

export interface Limits {
  artifacts: number;
  versionBytes: number;
  webhooks: number;
  storageBytes: number;
  monthlyRequests: number;
  /** New versions on artifacts the person owns, whoever saves them. null = no fixed limit. */
  monthlySaves: number | null;
}

export const FREE = {
  artifacts: 10,
  versionBytes: 10 * 1024 * 1024,
  webhooks: 0,
  storageBytes: 100 * 1024 * 1024,
  monthlyRequests: 5_000,
  monthlySaves: 100,
} as const satisfies Limits;
/**
 * Free accounts keep the newest 10 versions of each artifact (decisions #17); only Pro may change
 * it. Artifacts are never deleted to make room: past the limit, creating one is refused.
 */
export const FREE_RETENTION = { max_artifacts: null, max_versions: 10 } as const;

/**
 * The limits announced on 2026-12-31 (decisions #22: 10 artifacts, 100 saves, and storage and agent
 * requests enforced) start at FREE_LIMITS_FROM. Until then they're shown, and only the old
 * 25 artifacts are enforced.
 */
let limitsFrom = 0;
const OLD_FREE_ARTIFACTS = 25;
export function setFreeLimitsFrom(iso: string | undefined): void {
  limitsFrom = (iso && Date.parse(iso)) || 0;
}
export const freeLimitsOn = (now = Date.now()): boolean => now >= limitsFrom;
export const freeArtifactCap = (now = Date.now()): number => (freeLimitsOn(now) ? FREE.artifacts : OLD_FREE_ARTIFACTS);
/** When the limits start, while that's still ahead; else null. */
export const freeLimitsStart = (now = Date.now()): string | null => (freeLimitsOn(now) ? null : new Date(limitsFrom).toISOString());
/** A UTC day in words, for messages. */
export const startDay = (iso: string): string => new Date(iso).toLocaleDateString("en-US", { year: "numeric", month: "long", day: "numeric", timeZone: "UTC" });

export const PRO_LIMITS: Limits = {
  artifacts: LIMITS.artifacts,
  versionBytes: LIMITS.versionBytes,
  webhooks: 10,
  storageBytes: 2 * 1024 * 1024 * 1024,
  monthlyRequests: 100_000,
  monthlySaves: null,
};

/** Set per request by the Worker (its PUBLIC_URL), for the link in 402 messages. */
let siteUrl = "";
export function setSiteUrl(url: string): void {
  siteUrl = url;
}
export const proUrl = () => `${siteUrl}${PRO.accountPath}`;

export async function planFor(db: Db, userId: string, email?: string): Promise<{ status: ProStatus; limits: Limits }> {
  const status = await proStatus(db, userId, email);
  return { status, limits: status.pro ? PRO_LIMITS : FREE };
}
