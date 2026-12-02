// Per-user retention policies (max recent artifacts, max recent versions per artifact) and
// monthly usage accounting (storage bytes + API/MCP requests).
// Favorite artifacts (starred by their owner) are always exempt from automatic deletion and pruning.
import type { Manifest } from "@folio/core";
import { planFor } from "./plan.ts";
import { BUCKET, type Db } from "./store.ts";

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
 * Deletes the oldest non-favorite artifacts owned by `userId` beyond `keepCount`.
 * Favorite artifacts (starred by `userId`) are never counted toward `keepCount` and never deleted.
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
  const nonFav = (owned ?? []).filter((r) => !favIds.has(r.id as string));
  const toDelete = nonFav.slice(keepCount);
  for (const r of toDelete) {
    await deleteArtifactById(r.id as string);
  }
  return toDelete.length;
}

/**
 * Keeps only the most recent `maxVersions` versions of `artifactId` and garbage-collects
 * any blobs no longer referenced by remaining versions. Skips artifacts favorited by `ownerId`.
 */
export async function pruneArtifactVersions(db: Db, artifactId: string, ownerId: string, maxVersions: number): Promise<number> {
  if (maxVersions < 1) return 0;
  const { data: fav } = await db
    .from("favorites")
    .select("artifact_id")
    .eq("user_id", ownerId)
    .eq("artifact_id", artifactId)
    .maybeSingle();
  if (fav) return 0;

  const { data: versions } = await db
    .from("versions")
    .select("number, manifest")
    .eq("artifact_id", artifactId)
    .order("number", { ascending: false });
  if (!versions || versions.length <= maxVersions) return 0;

  const kept = versions.slice(0, maxVersions);
  const dropped = versions.slice(maxVersions);
  const dropNumbers = dropped.map((v) => v.number as number);

  await db.from("versions").delete().eq("artifact_id", artifactId).in("number", dropNumbers);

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
  const snapPaths = dropNumbers.flatMap((n) => [`${artifactId}/watch-v${n}.png`, `${artifactId}/og-${n}.png`]);
  for (let i = 0; i < snapPaths.length; i += 100) {
    await db.storage.from(BUCKET).remove(snapPaths.slice(i, i + 100)).catch(() => undefined);
  }

  return dropNumbers.length;
}

/** Enforces version retention across all non-favorite artifacts owned by `userId`. */
export async function pruneAllUserVersions(db: Db, userId: string, defaultMaxVersions: number | null): Promise<number> {
  const { data: owned } = await db.from("artifacts").select("id, max_versions").eq("owner_id", userId);
  let total = 0;
  for (const row of owned ?? []) {
    const limit = (row.max_versions as number | null | undefined) ?? defaultMaxVersions;
    if (limit !== null && limit >= 1) {
      total += await pruneArtifactVersions(db, row.id as string, userId, limit);
    }
  }
  return total;
}

/** Fire-and-forget increment of the user's monthly API or MCP request counter. */
export async function recordUsage(db: Db, userId: string, kind: "api" | "mcp"): Promise<void> {
  const { period } = currentPeriod();
  await db.rpc("record_usage", { p_user: userId, p_period: period, p_kind: kind, p_count: 1 }).then(
    () => undefined,
    () => undefined
  );
}

/** Computes storage and monthly request usage against the user's current plan limits. */
export async function getUsageSummary(db: Db, userId: string, email?: string): Promise<UsageSummary> {
  const { period, period_start, period_end } = currentPeriod();
  const [{ limits }, statsRes, usageRes] = await Promise.all([
    planFor(db, userId, email),
    db.rpc("user_storage_stats", { p_user: userId }),
    db.from("monthly_usage").select("requests, api_requests, mcp_requests").eq("user_id", userId).eq("period", period).maybeSingle(),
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
  };
}
