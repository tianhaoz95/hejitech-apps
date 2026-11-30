// The MCP Worker's pure parts (the tools against a database are covered by scripts/test-mcp.mjs).
import { describe, expect, it } from "vitest";
import { callTool, caregivers, fieldDocs, handleMcp, TOOLS, toInstant, uuidFrom, type Caller, type Db } from "../src/worker/mcp.ts";

describe("import_events helpers", () => {
  it("reads times with an offset as they are", () => {
    expect(toInstant("2026-01-05T14:30:00+02:00")).toBe("2026-01-05T12:30:00.000Z");
    expect(toInstant("2026-01-05T14:30:00Z")).toBe("2026-01-05T14:30:00.000Z");
  });

  it("reads local times in the export's zone, across daylight saving", () => {
    expect(toInstant("2026-01-05 14:30", "America/Los_Angeles")).toBe("2026-01-05T22:30:00.000Z");
    expect(toInstant("2026-07-05T14:30:00", "America/Los_Angeles")).toBe("2026-07-05T21:30:00.000Z");
    expect(toInstant("2026-03-08 03:30", "America/New_York")).toBe("2026-03-08T07:30:00.000Z");
    expect(toInstant("2026-11-01 00:30", "America/New_York")).toBe("2026-11-01T04:30:00.000Z");
    expect(toInstant("2026-01-05 09:00", "Asia/Kolkata")).toBe("2026-01-05T03:30:00.000Z");
  });

  it("refuses a local time without a zone, and nonsense", () => {
    expect(() => toInstant("2026-01-05 10:00")).toThrow(/no offset: pass timezone/);
    expect(() => toInstant("yesterday at noon", "UTC")).toThrow(/can't read time/);
  });

  it("gives the same row the same id, and different rows different ones", async () => {
    const a = await uuidFrom("household|Huckleberry|row-1|child");
    expect(a).toBe(await uuidFrom("household|Huckleberry|row-1|child"));
    expect(a).not.toBe(await uuidFrom("household|Huckleberry|row-2|child"));
    expect(a).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-5[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
  });
});

describe("list_event_types field docs", () => {
  it("documents the spec-described fields of the tap-logged types", () => {
    expect(fieldDocs("medication")).toEqual({ medicine: "text (required)", dose: "text" });
    expect(fieldDocs("temperature")).toEqual({ temp_c: "number, degrees Celsius (required)" });
    expect(fieldDocs("potty").result).toBe("pee | poop | both | tried (required)");
    expect(fieldDocs("diaper")).toEqual({
      kind: "wet | dirty | both | dry (required)",
      stool_color: "yellow | brown | green | black | red | white (optional, dirty diapers)",
    });
  });
});

describe("caregivers", () => {
  it("adds the role a caregiver gave themselves", () => {
    const members = [{ user_id: "a", display_name: "Sam" }, { user_id: "b", display_name: "Rita" }];
    expect(caregivers(members, { caregivers: [{ id: "a", role: "Dad" }, { id: "b", role: " " }] })).toEqual(["Sam (Dad)", "Rita"]);
    expect(caregivers(members, {})).toEqual(["Sam", "Rita"]);
  });
});

describe("tools", () => {
  // what the Claude and ChatGPT directories require of every tool
  it("each has a title and says whether it only reads or can destroy", () => {
    for (const t of TOOLS) {
      expect(t.title, t.name).toBeTruthy();
      expect(t.annotations?.title, t.name).toBe(t.title);
      const a = t.annotations as { readOnlyHint?: boolean; destructiveHint?: boolean };
      expect(a.readOnlyHint === true || typeof a.destructiveHint === "boolean", t.name).toBe(true);
    }
  });

  it("exposes get_daily_summary with date and child arguments", () => {
    const summaryTool = TOOLS.find((t) => t.name === "get_daily_summary");
    expect(summaryTool).toBeDefined();
    expect(summaryTool?.annotations?.readOnlyHint).toBe(true);
    expect(summaryTool?.inputSchema?.properties?.date).toBeDefined();
    expect(summaryTool?.inputSchema?.properties?.child).toBeDefined();
  });
});

describe("MCP robustness", () => {
  const caller: Caller = { userId: "u1", householdId: "h1", scope: "write", via: "token" };

  function stubDb(handlers: Record<string, (ops: { method: string; args: unknown[] }[]) => unknown>): Db {
    return {
      from(table: string) {
        const ops: { method: string; args: unknown[] }[] = [];
        const q: Record<string, unknown> = new Proxy(
          {},
          {
            get(_t, prop: string) {
              if (prop === "then") {
                return (resolve: (v: unknown) => void, reject: (e: unknown) => void) => {
                  Promise.resolve(handlers[table]?.(ops) ?? { data: [], error: null }).then(resolve, reject);
                };
              }
              return (...args: unknown[]) => {
                ops.push({ method: prop, args });
                return q;
              };
            },
          },
        );
        return q;
      },
    } as unknown as Db;
  }

  it("rejects non-object JSON-RPC bodies cleanly", async () => {
    const db = stubDb({});
    for (const body of ["null", "[]", '"hi"', "42", "{}"]) {
      const res = await handleMcp(new Request("https://x/mcp", { method: "POST", body }), caller, db);
      expect(res.status).toBe(400);
      const j = (await res.json()) as { error: { code: number } };
      expect(j.error.code).toBe(-32600);
    }
  });

  it("guards empty children and validates timestamps and limits", async () => {
    const emptyHouseholdDb = stubDb({
      households: () => ({ data: { id: "h1", name: "Home", settings: {} }, error: null }),
      babies: () => ({ data: [], error: null }),
      members: () => ({ data: [], error: null }),
      events: () => ({ data: null, error: null }),
    });
    await expect(callTool("get_baby_profile", {}, caller, emptyHouseholdDb, "test")).rejects.toThrow(/no children/);
    await expect(callTool("undo_event", { id: "e1" }, caller, emptyHouseholdDb, "test")).rejects.toThrow(/no children/);
    await expect(callTool("resolve_duplicate", { original: "a", duplicate: "b", resolution: "merge" }, caller, emptyHouseholdDb, "test")).rejects.toThrow(/no children/);

    const oneChildDb = stubDb({
      households: () => ({ data: { id: "h1", name: "Home", settings: {} }, error: null }),
      babies: () => ({ data: [{ id: "b1", name: "Milo", birth_date: null, settings: null, position: 0, archived_at: null }], error: null }),
      members: () => ({ data: [], error: null }),
      events: () => ({ data: [], error: null }),
    });
    await expect(callTool("list_events", { since: "not-a-date" }, caller, oneChildDb, "test")).rejects.toThrow(/invalid since/);
    await expect(callTool("list_events", { until: "not-a-date" }, caller, oneChildDb, "test")).rejects.toThrow(/invalid until/);
    await expect(callTool("list_events", { limit: -5 }, caller, oneChildDb, "test")).rejects.toThrow(/limit/);
    await expect(callTool("log_event", { type: "diaper", fields: { kind: "wet" }, occurred_at: "not-a-date" }, caller, oneChildDb, "test")).rejects.toThrow(/invalid occurred_at/);
  });

  it("deduplicates import_events within a batch and uses upsert ignoreDuplicates", async () => {
    let upserted: unknown[] = [];
    let upsertOpts: unknown = null;
    const db = stubDb({
      households: () => ({ data: { id: "h1", name: "Home", settings: {} }, error: null }),
      babies: () => ({ data: [{ id: "b1", name: "Milo", birth_date: null, settings: null, position: 0, archived_at: null }], error: null }),
      members: () => ({ data: [], error: null }),
      events: (ops) => {
        const up = ops.find((o) => o.method === "upsert");
        if (up) {
          upserted = up.args[0] as unknown[];
          upsertOpts = up.args[1];
          return { data: null, error: null };
        }
        return { data: [], error: null };
      },
    });
    const res = await callTool("import_events", {
      source: "CSV",
      events: [
        { type: "diaper", occurred_at: "2026-10-22T10:00:00Z", fields: { kind: "wet" }, source_id: "row-1" },
        { type: "diaper", occurred_at: "2026-10-22T10:00:00Z", fields: { kind: "wet" }, source_id: "row-1" },
      ],
    }, caller, db, "test") as { imported: number };
    expect(res.imported).toBe(1);
    expect(upserted.length).toBe(1);
    expect(upsertOpts).toEqual({ onConflict: "id", ignoreDuplicates: true });
  });

  it("paginates undo_import past 1000 rows", async () => {
    const page1 = Array.from({ length: 1000 }, (_, i) => ({ id: `e-${i}`, baby_id: "b1" }));
    const page2 = Array.from({ length: 50 }, (_, i) => ({ id: `e-${1000 + i}`, baby_id: "b1" }));
    const inserted: unknown[] = [];
    const db = stubDb({
      households: () => ({ data: { id: "h1", name: "Home", settings: {} }, error: null }),
      babies: () => ({ data: [{ id: "b1", name: "Milo", birth_date: null, settings: null, position: 0, archived_at: null }], error: null }),
      members: () => ({ data: [], error: null }),
      events: (ops) => {
        const ins = ops.find((o) => o.method === "insert");
        if (ins) {
          inserted.push(...(ins.args[0] as unknown[]));
          return { data: null, error: null };
        }
        const isImportQuery = ops.some((o) => o.method === "eq" && o.args[0] === "provenance->>import_id");
        const rangeOp = ops.find((o) => o.method === "range");
        const from = (rangeOp?.args[0] as number | undefined) ?? 0;
        if (isImportQuery) {
          return { data: from === 0 ? page1 : from === 1000 ? page2 : [], error: null };
        }
        return { data: [], error: null };
      },
    });
    const res = await callTool("undo_import", { import_id: "imp-1" }, caller, db, "test") as { undone: number };
    expect(res.undone).toBe(1050);
    expect(inserted.length).toBe(1050);
  });
});
