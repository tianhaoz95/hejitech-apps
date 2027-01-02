import { describe, expect, it, vi } from "vitest";
import { currentPeriod, parseRetentionLimit, pruneArtifactVersions, pruneUserArtifacts } from "../src/worker/retention.ts";
import type { Db } from "../src/worker/store.ts";

describe("retention helpers", () => {
  it("computes the UTC monthly billing period", () => {
    const p = currentPeriod(new Date("2026-12-15T18:30:00Z"));
    expect(p).toEqual({
      period: "2026-12",
      period_start: "2026-12-01T00:00:00.000Z",
      period_end: "2027-01-01T00:00:00.000Z",
    });
  });

  it("validates retention limits", () => {
    expect(parseRetentionLimit(null, "max_artifacts")).toBeNull();
    expect(parseRetentionLimit("", "max_artifacts")).toBeNull();
    expect(parseRetentionLimit(10, "max_artifacts")).toBe(10);
    expect(parseRetentionLimit("25", "max_versions")).toBe(25);
    expect(() => parseRetentionLimit(0, "max_artifacts")).toThrow();
    expect(() => parseRetentionLimit(-3, "max_artifacts")).toThrow();
    expect(() => parseRetentionLimit("abc", "max_versions")).toThrow();
    expect(() => parseRetentionLimit(99_999, "max_versions")).toThrow();
  });

  it("counts favorites toward the limit but deletes only the oldest non-favorites", async () => {
    const owned = [{ id: "a1" }, { id: "a2-fav" }, { id: "a3" }, { id: "a4-fav" }, { id: "a5" }];
    const favs = [{ artifact_id: "a2-fav" }, { artifact_id: "a4-fav" }];
    const db = {
      from: (table: string) => ({
        select: () => ({
          eq: () =>
            table === "artifacts"
              ? { order: () => ({ order: async () => ({ data: owned }) }) }
              : Promise.resolve({ data: favs }),
        }),
      }),
    } as unknown as Db;

    const deleted: string[] = [];
    const n = await pruneUserArtifacts(db, "u1", 4, async (id) => {
      deleted.push(id);
    });
    expect(n).toBe(1);
    expect(deleted).toEqual(["a5"]);

    // More favorites than the limit: every favorite stays, every other artifact goes.
    const all: string[] = [];
    expect(await pruneUserArtifacts(db, "u1", 1, async (id) => void all.push(id))).toBe(3);
    expect(all).toEqual(["a1", "a3", "a5"]);
  });

  it("prunes older versions and deletes only unreferenced blobs", async () => {
    const deletedVersions: number[] = [];
    const deletedBlobs: string[] = [];
    const removedStorage: string[] = [];

    const versions = [
      { number: 3, manifest: { "index.html": { hash: "h3" }, "shared.css": { hash: "hs" } } },
      { number: 2, manifest: { "index.html": { hash: "h2" }, "shared.css": { hash: "hs" } } },
      { number: 1, manifest: { "index.html": { hash: "h1" }, "old.png": { hash: "hbin" } } },
    ];
    const blobs = [
      { hash: "h3", in_storage: false },
      { hash: "h2", in_storage: false },
      { hash: "hs", in_storage: false },
      { hash: "h1", in_storage: false },
      { hash: "hbin", in_storage: true },
    ];

    const db = {
      from: (table: string) => ({
        select: () => ({
          eq: (_col: string, _val: string) => {
            if (table === "versions") {
              return { order: async () => ({ data: versions }) };
            }
            if (table === "blobs") {
              return Promise.resolve({ data: blobs });
            }
            throw new Error(`unexpected select ${table}`);
          },
        }),
        delete: () => ({
          eq: () => ({
            in: async (_col: string, vals: (number | string)[]) => {
              if (table === "versions") deletedVersions.push(...(vals as number[]));
              if (table === "blobs") deletedBlobs.push(...(vals as string[]));
              return { error: null };
            },
          }),
        }),
      }),
      storage: {
        from: () => ({
          remove: vi.fn(async (paths: string[]) => {
            removedStorage.push(...paths);
            return { data: [], error: null };
          }),
        }),
      },
    } as unknown as Db;

    const pruned = await pruneArtifactVersions(db, "a1", 2);
    expect(pruned).toBe(1);
    expect(deletedVersions).toEqual([1]);
    expect(deletedBlobs).toEqual(["h1", "hbin"]);
    expect(removedStorage).toContain("a1/hbin");
    // The dropped version's pictures, under the names og.ts and /snapshot store them.
    expect(removedStorage).toContain("a1/og-v1.png");
    expect(removedStorage).toContain("a1/watch-v1.png");
  });
});
