import { describe, expect, it } from "vitest";
import { authorOf, can, mayChange, type Household } from "../src/logmodel.ts";
import type { LogEvent } from "@weehours/core";

const h = (perms?: Record<string, boolean>): Household => ({
  id: "h", name: "H", baby_id: "b", baby_name: "B", birth_date: null,
  caregivers: [{ id: "owner", name: "O", access: "owner" }, { id: "dad", name: "D" }, { id: "nanny", name: "N", access: "caregiver", perms }],
});
const ev = (id: string, by: string, extra: Partial<LogEvent> = {}): LogEvent => ({
  id, household_id: "h", baby_id: "b", type: "diaper", fields: {}, occurred_at: "2026-12-26T10:00:00Z", logged_at: "2026-12-26T10:00:00Z",
  logged_by: by, provenance: { surface: "phone", input: "tap" }, supersedes: null, session_id: null, ...extra,
} as LogEvent);

describe("household access (weehours.can, events_permitted)", () => {
  it("lets owners and parents (and members from before roles) do everything", () => {
    for (const p of ["edit_others", "photos", "invite", "settings"] as const) {
      expect(can(h(), "owner", p)).toBe(true);
      expect(can(h(), "dad", p)).toBe(true);
    }
  });
  it("gives a caregiver photos by default and the rest only when switched on", () => {
    expect(can(h(), "nanny", "photos")).toBe(true);
    expect(can(h(), "nanny", "edit_others")).toBe(false);
    expect(can(h(), "nanny", "settings")).toBe(false);
    expect(can(h({ settings: true, photos: false }), "nanny", "settings")).toBe(true);
    expect(can(h({ photos: false }), "nanny", "photos")).toBe(false);
  });
  it("finds who first logged an entry through its edits", () => {
    const a = ev("a", "dad"), b = ev("b", "owner", { supersedes: "a" });
    expect(authorOf([a, b], b)).toBe("dad");
  });
  it("lets a caregiver change their own entries, finish others' sessions and fill in details", () => {
    const mine = ev("m", "nanny"), theirs = ev("t", "dad");
    const ongoing = ev("o", "dad", { type: "feed.bottle", fields: { ongoing: true } });
    const needs = ev("n", "dad", { fields: { needs_details: true } });
    const all = [mine, theirs, ongoing, needs];
    expect(mayChange(h(), "nanny", all, mine)).toBe(true);
    expect(mayChange(h(), "nanny", all, theirs)).toBe(false);
    expect(mayChange(h(), "nanny", all, theirs, "edit")).toBe(false);
    expect(mayChange(h(), "nanny", all, ongoing, "edit")).toBe(true);
    expect(mayChange(h(), "nanny", all, ongoing, "undo")).toBe(false);
    expect(mayChange(h(), "nanny", all, needs, "edit")).toBe(true);
    expect(mayChange(h({ edit_others: true }), "nanny", all, theirs)).toBe(true);
  });
});
