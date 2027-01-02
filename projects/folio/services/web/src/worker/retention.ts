// Per-user retention policies (max recent artifacts, max recent versions per artifact) and
// monthly usage accounting (storage bytes + API/MCP requests).
// Favorite artifacts (starred by their owner) are never deleted automatically, but their old versions
// are trimmed like any other's. Free accounts get the fixed FREE_RETENTION preset; Pro sets its own.
import type { Manifest } from "@folio/core";
import { FREE_RETENTION, freeLimitsStart, planFor } from "./plan.ts";
import { BUCKET, ogKey, watchKey, type Db } from "./store.ts";

export interface RetentionSettings {
  max_artifacts: number | null;
  max_versions: number | null;
}

export interface UsageSummary {
  period: string;
  period_start: string;
  period_end: string;
  storage_bytes: number;
  storage_limit_bytes: number;
  requests: number;
  api_requests: number;
  mcp_requests: number;
  requests_limit: number;
  artifacts: number;
  favorite_artifacts: number;
  artifacts_limit: number;
  versions: number;
  /** New versions this month on artifacts they own; saves_limit is null with Pro. */
  saves: number;
  saves_limit: number | null;
  /** Free plan: when its limits start being enforced, while that's ahead. */
  limits_start: string | null;
}

export const MAX_RETENTION_VALUE = 10_000;

/** Returns the current UTC monthly billing period (`YYYY-MM`) and its ISO bounds. */
export function currentPeriod(now = new Date()): { period: string; period_start: string; period_end: string } {
  const y = now.getUTCFullYear();
  const m = now.getUTCMonth();
  const start = new Date(Date.UTC(y, m, 1, 0, 0, 0, 0));
  const end = new Date(Date.UTC(y, m + 1, 1, 0, 0, 0, 0));
  const period = `${y}-${String(m + 1).padStart(2, "0")}`;
  return { period, period_start: start.toISOString(), period_end: end.toISOString() };
}

/** Parses a retention limit: null/"" = unlimited, else an integer in 1..MAX_RETENTION_VALUE. */
export function parseRetentionLimit(raw: unknown, field: string): number | null {
  if (raw === null || raw === "") return null;
  const n = typeof raw === "number" ? raw : typeof raw === "string" && /^\d+$/.test(raw.trim()) ? Number(raw.trim()) : NaN;
  if (!Number.isInteger(n) || n < 1 || n > MAX_RETENTION_VALUE) {
    throw new Error(`${field} must be blank (unlimited) or a whole number between 1 and ${MAX_RETENTION_VALUE.toLocaleString()}.`);
  }
  return n;
}

export async function getUserSettings(db: Db, userId: string): Promise<RetentionSettings> {
  const { data } = await db.from("user_settings").select("max_artifacts, max_versions").eq("user_id", userId).maybeSingle();
  return {
    max_artifacts: (data?.max_artifacts as number | null | undefined) ?? null,
    max_versions: (data?.max_versions as number | null | undefined) ?? null,
  };
}

/**
 * The retention that applies to `userId`'s artifacts: the fixed free preset (locked) or, with Pro,
 * what they saved (null = unlimited) and each artifact's own max_versions.
 */
export async function effectiveRetention(
  db: Db,
  userId: string,
  email?: string
): Promise<{ retention: RetentionSettings; locked: boolean }> {
  const { status } = await planFor(db, userId, email);
  if (!status.pro) return { retention: { ...FREE_RETENTION }, locked: true };
  return { retention: await getUserSettings(db, userId), locked: false };
}

/**
 * Deletes the oldest artifacts owned by `userId` until at most `keepCount` remain.
 * Favorites (starred by `userId`) count toward `keepCount` but are never deleted, so a person with
 * more favorites than `keepCount` keeps them all and loses every other artifact.
 */
export async function pruneUserArtifacts(
  db: Db,
  userId: string,
  keepCount: number,
  deleteArtifactById: (id: string) => Promise<void>
): Promise<number> {
  if (keepCount < 0) keepCount = 0;
  const [{ data: owned }, { data: favs }] = await Promise.all([
    db.from("artifacts").select("id").eq("owner_id", userId).order("updated_at", { ascending: false }).order("created_at", { ascending: false }),
    db.from("favorites").select("artifact_id").eq("user_id", userId),
  ]);
  const favIds = new Set((favs ?? []).map((r) => r.artifact_id as string));
  const all = owned ?? [];
  const favCount = all.filter((r) => favIds.has(r.id as string)).length;
  const nonFav = all.filter((r) => !favIds.has(r.id as string));
  const toDelete = nonFav.slice(Math.max(0, keepCount - favCount));
  for (const r of toDelete) {
    await deleteArtifactById(r.id as string);
  }
  return toDelete.length;
}

/**
 * Keeps only the most recent `maxVersions` versions of `artifactId` (favorite or not) and
 * garbage-collects any blobs no longer referenced by remaining versions.
 */
export async function pruneArtifactVersions(db: Db, artifactId: string, maxVersions: number): Promise<number> {
  if (maxVersions < 1) return 0;
  const { data: versions } = await db
    .from("versions")
    .select("number, manifest")
    .eq("artifact_id", artifactId)
    .order("number", { ascending: false });
  if (!versions || versions.length <= maxVersions) return 0;

  const kept = versions.slice(0, maxVersions);
  const dropped = versions.slice(maxVersions);
  const dropNumbers = dropped.map((v) => v.number as number);

  const { error: delError } = await db.from("versions").delete().eq("artifact_id", artifactId).in("number", dropNumbers);
  if (delError) throw new Error(`couldn't prune versions: ${delError.message}`);

  // Collect every blob hash still referenced by any kept version.
  const referenced = new Set<string>();
  for (const v of kept) {
    const manifest = (v.manifest ?? {}) as Manifest;
    for (const f of Object.values(manifest)) {
      if (f?.hash) referenced.add(f.hash);
    }
  }

  const { data: blobs } = await db.from("blobs").select("hash, in_storage").eq("artifact_id", artifactId);
  const orphanRows = (blobs ?? []).filter((b) => !referenced.has(b.hash as string));
  if (orphanRows.length) {
    const storagePaths = orphanRows.filter((b) => b.in_storage).map((b) => `${artifactId}/${b.hash as string}`);
    for (let i = 0; i < storagePaths.length; i += 100) {
      await db.storage.from(BUCKET).remove(storagePaths.slice(i, i + 100)).catch(() => undefined);
    }
    const orphanHashes = orphanRows.map((b) => b.hash as string);
    for (let i = 0; i < orphanHashes.length; i += 100) {
      await db.from("blobs").delete().eq("artifact_id", artifactId).in("hash", orphanHashes.slice(i, i + 100));
    }
  }

  // Best-effort cleanup of cached watch/OG snapshots for dropped versions.
  const snapPaths = dropNumbers.flatMap((n) => [watchKey(artifactId, n), ogKey(artifactId, n)]);
  for (let i = 0; i < snapPaths.length; i += 100) {
    await db.storage.from(BUCKET).remove(snapPaths.slice(i, i + 100)).catch(() => undefined);
  }

  return dropNumbers.length;
}

/**
 * Enforces version retention across every artifact owned by `userId`. With `useOverrides` (Pro) an
 * artifact's own max_versions wins over `defaultMaxVersions`; the free preset ignores overrides.
 */
export async function pruneAllUserVersions(db: Db, userId: string, defaultMaxVersions: number | null, useOverrides = true): Promise<number> {
  const { data: owned } = await db.from("artifacts").select("id, max_versions").eq("owner_id", userId);
  let total = 0;
  for (const row of owned ?? []) {
    const limit = (useOverrides ? (row.max_versions as number | null | undefined) : null) ?? defaultMaxVersions;
    if (limit !== null && limit >= 1) {
      total += await pruneArtifactVersions(db, row.id as string, limit);
    }
  }
  return total;
}

/** Counts one API or MCP request; resolves to the month's total, or null when counting failed (never throws). */
export async function recordUsage(db: Db, userId: string, kind: "api" | "mcp"): Promise<number | null> {
  const { period } = currentPeriod();
  return db.rpc("record_usage", { p_user: userId, p_period: period, p_kind: kind, p_count: 1 }).then(
    ({ data }) => (data == null ? null : Number(data)),
    () => null
  );
}

/** Computes storage and monthly request usage against the user's current plan limits. */
export async function getUsageSummary(db: Db, userId: string, email?: string): Promise<UsageSummary> {
  const { period, period_start, period_end } = currentPeriod();
  const [{ status, limits }, statsRes, usageRes] = await Promise.all([
    planFor(db, userId, email),
    db.rpc("user_storage_stats", { p_user: userId }),
    db.from("monthly_usage").select("requests, api_requests, mcp_requests, saves").eq("user_id", userId).eq("period", period).maybeSingle(),
  ]);
  const statsRow = Array.isArray(statsRes.data) ? statsRes.data[0] : statsRes.data;
  return {
    period,
    period_start,
    period_end,
    storage_bytes: Number(statsRow?.storage_bytes ?? 0),
    storage_limit_bytes: limits.storageBytes,
    requests: Number(usageRes.data?.requests ?? 0),
    api_requests: Number(usageRes.data?.api_requests ?? 0),
    mcp_requests: Number(usageRes.data?.mcp_requests ?? 0),
    requests_limit: limits.monthlyRequests,
    artifacts: Number(statsRow?.artifact_count ?? 0),
    favorite_artifacts: Number(statsRow?.favorite_count ?? 0),
    artifacts_limit: limits.artifacts,
    versions: Number(statsRow?.version_count ?? 0),
    saves: Number(usageRes.data?.saves ?? 0),
    saves_limit: limits.monthlySaves,
    limits_start: status.pro ? null : freeLimitsStart(),
  };
}
