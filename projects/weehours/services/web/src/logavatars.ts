// Premade avatars for household members, so everyone can see at a glance who logged what. The key
// is what's saved (weehours.members.avatar, set_avatar); the same list, in the same order, is in the
// iPhone app (Avatars in HouseholdViews.swift) and Android (Avatars.kt).
import { el } from "./logui.ts";
import type { Member } from "./logmodel.ts";

export const AVATARS: { key: string; emoji: string; bg: string }[] = [
  { key: "bear", emoji: "🐻", bg: "#f3dcc4" },
  { key: "fox", emoji: "🦊", bg: "#fbd9c0" },
  { key: "bunny", emoji: "🐰", bg: "#f6dbe6" },
  { key: "panda", emoji: "🐼", bg: "#e3e6ea" },
  { key: "koala", emoji: "🐨", bg: "#dfe3ec" },
  { key: "lion", emoji: "🦁", bg: "#fbe8b5" },
  { key: "tiger", emoji: "🐯", bg: "#fde2b8" },
  { key: "frog", emoji: "🐸", bg: "#d8efcf" },
  { key: "penguin", emoji: "🐧", bg: "#d6e7f5" },
  { key: "owl", emoji: "🦉", bg: "#eadfd2" },
  { key: "whale", emoji: "🐳", bg: "#cfe8f3" },
  { key: "chick", emoji: "🐥", bg: "#fbf0b8" },
];

export const avatarOf = (key: string | null | undefined) => AVATARS.find((a) => a.key === key) ?? null;

/** A member's avatar: their premade one, else their initial on a neutral circle. */
export function avatarEl(m: Pick<Member, "name" | "avatar"> | undefined, size = 32): HTMLElement {
  const a = avatarOf(m?.avatar);
  const style = `width:${size}px;height:${size}px;font-size:${Math.round(size * (a ? 0.6 : 0.45))}px${a ? `;background:${a.bg}` : ""}`;
  return el("span", { class: `avatar${a ? "" : " initial"}`, style, "aria-hidden": "true" }, a ? a.emoji : (m?.name?.trim()[0] ?? "?").toUpperCase());
}
