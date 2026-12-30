// The web log's Household tab (the app's Settings → Household, Children and Tracking) and the first
// run for an account without a household: create one, or join a partner's with an invite code.
// Everything goes through the same RPCs as the phones (Sync.swift): update_household with the whole
// settings object, save_babies / delete_baby for children, create_invite / join_household,
// set_display_name.
import { t, dur, getLang, setLang, LANGS } from "./logi18n.ts";
import { rhythmOn, setRhythmOn } from "./logrhythm.ts";
import { setupSheet } from "./logsimple.ts";
import { notificationsSupported, reminderSettings, remindersOn, setRemindersOn } from "./logreminders.ts";
import { registry } from "@weehours/core";
import { supabase } from "./supabase.ts";
import {
  access, accessOf, babyRow, can, children, isExpected, newHouseholdSettings, PERM_DEFAULT, PERMS, updateHouseholdArgs, withRole,
  type Access, type Child, type Entitlement, type Household, type Member, type Perm,
} from "./logmodel.ts";
import { AVATARS, avatarEl } from "./logavatars.ts";
import { btn, el, inline, localDay, numberInput, section, switchInput, switchRow, toast } from "./logui.ts";
import { categoryIcon, icon } from "./logicons.ts";

async function rpc<T>(fn: string, args: Record<string, unknown> = {}): Promise<T> {
  const { data, error } = await supabase.rpc(fn, args);
  if (error) throw new Error(error.message);
  return data as T;
}

/** Runs a change, reports it, reloads the page state. */
async function run(what: string, work: () => Promise<unknown>, reload: () => Promise<void>) {
  try {
    await work();
    toast(what);
    await reload();
    return true;
  } catch (e) {
    toast((e as Error).message);
    return false;
  }
}

const field = (label: string, input: Node, hint?: string) =>
  el("label", { class: "field" }, el("span", {}, label), input, hint ? el("small", { class: "muted" }, hint) : null);

function textInput(value: string, attrs: Record<string, string | boolean> = {}) {
  const i = el("input", { type: "text", maxlength: "60", ...attrs });
  i.value = value;
  return i;
}

function dateInput(value: string | null | undefined, attrs: Record<string, string | boolean> = {}) {
  const i = el("input", { type: "date", ...attrs });
  i.value = value ?? "";
  return i;
}

// ------------------------------------------------------------------ first run

export function setupView(opts: { me: string; email: string; reload: () => Promise<void> }) {
  const myName = textInput("", { placeholder: t("Your name"), required: true, autocomplete: "given-name" });
  const baby = textInput("", { placeholder: t("Baby's name"), required: true });
  const born = switchInput(true);
  const date = dateInput(null, { max: localDay(new Date()) });
  const dateLabel = el("span", {}, t("Birth date"));
  born.addEventListener("change", () => {
    dateLabel.textContent = born.checked ? t("Birth date") : t("Due date");
    date.max = born.checked ? localDay(new Date()) : "";
    date.min = born.checked ? "" : localDay(new Date());
  });
  const create = el("form", { class: "editform" },
    field(t("Your name"), myName, t("How your household sees you.")),
    field(t("Baby's name"), baby),
    switchRow(born, t("Already born")),
    el("label", { class: "field" }, dateLabel, date),
    el("button", { class: "btn primary", type: "submit" }, t("Create household")));
  create.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const id = crypto.randomUUID(), babyId = crypto.randomUUID();
    const name = t("{name}'s family", { name: baby.value.trim() });
    await run(t("Household created"), async () => {
      await rpc("create_household", {
        p_id: id, p_name: name, p_baby_id: babyId, p_baby_name: baby.value.trim(),
        p_birth_date: born.checked && date.value ? date.value : null,
        p_settings: newHouseholdSettings(id, name, opts.me, myName.value.trim()),
        p_display_name: myName.value.trim(),
      });
      if (!born.checked && date.value) {
        // the due date lives in the child's settings; expecting a child turns on movements
        await rpc("save_babies", { p_babies: [babyRow({ id: babyId, name: baby.value.trim(), birth_date: null, due_date: date.value })] });
        const h = await rpc<Household>("my_household");
        await rpc("update_household", updateHouseholdArgs(h, { categories: [...(h.categories ?? []), "movement"] }));
      }
    }, opts.reload);
  });

  const code = textInput("", { placeholder: t("Invite code"), required: true, autocapitalize: "characters", maxlength: "12" });
  const joinName = textInput("", { placeholder: t("Your name"), required: true, autocomplete: "given-name" });
  const join = el("form", { class: "editform" },
    field(t("Invite code"), code, t("Your partner makes one in Settings → Household → Invite, in the app or here.")),
    field(t("Your name"), joinName),
    el("button", { class: "btn primary", type: "submit" }, t("Join household")));
  join.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    await run(t("You joined the household"), () => rpc("join_household", { p_code: code.value.trim(), p_display_name: joinName.value.trim() }), opts.reload);
  });

  return [
    el("header", { class: "apphead" }, el("div", { class: "apphead-title" }, el("h1", {}, t("Welcome")), el("div", { class: "muted small" }, opts.email))),
    el("div", { class: "tabbody" },
      section(t("Start a household"), el("p", { class: "muted small" }, t("For you and your baby. You can invite a partner or caregiver afterwards.")), create),
      section(t("Or join one"), el("p", { class: "muted small" }, t("Someone already logs for your baby? Join them with their invite code.")), join)),
  ];
}

// ------------------------------------------------------------------ settings

export interface HouseholdCtx {
  h: Household;
  me: string;
  email: string;
  entitlement: Entitlement | null;
  reload: () => Promise<void>;
  signOut: () => Promise<void>;
}

function youCard(c: HouseholdCtx) {
  const mine = c.h.caregivers.find((x) => x.id === c.me);
  const name = textInput(mine?.name ?? "", { "aria-label": t("Your name"), required: true });
  const role = textInput(mine?.role ?? "", { "aria-label": t("Your role"), placeholder: t("Mom, Dad, Nanny… (optional)") });
  const form = el("form", { class: "editform" }, field(t("Your name"), name), field(t("Role"), role, t("Shown next to your name.")),
    el("button", { class: "btn secondary small", type: "submit" }, t("Save")));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    await run(t("Saved"), async () => {
      await rpc("set_display_name", { p_name: name.value.trim() });
      await rpc("update_household", updateHouseholdArgs(c.h, { caregivers: withRole(c.h, c.me, name.value.trim(), role.value) }));
    }, c.reload);
  });
  return section(t("You"), form);
}

export const accessLabel = (a: Access) => ({ owner: t("Owner"), parent: t("Parent"), caregiver: t("Caregiver") })[a];
const PERM_TEXT: Record<Perm, [string, string]> = {
  edit_others: ["Change others' entries", "Edit or undo what someone else logged"],
  photos: ["Add photos", "Attach pictures to entries"],
  invite: ["Invite people", "Invite codes and temporary caregiver passes"],
  settings: ["Children and household settings", "Add or edit children, tracking and reminders"],
};

/** One person in the household: avatar for them or the owner; role, switches, ownership and removal for the owner. */
function memberEditor(c: HouseholdCtx, m: Member) {
  const mine = accessOf(c.h, c.me), theirs = accessOf(c.h, m.id), self = m.id === c.me;
  const out: Node[] = [];
  if (self || mine === "owner") {
    out.push(el("div", { class: "gsub" }, t("Avatar")),
      el("div", { class: "avatars", role: "group", "aria-label": t("Avatar") },
        ...[null, ...AVATARS.map((a) => a.key)].map((key) => el("button", {
          type: "button", class: "avpick", "aria-pressed": String((m.avatar ?? null) === key), "aria-label": key ?? t("Initial"),
          onclick: () => void run(t("Saved"), () => rpc("set_avatar", { p_user: m.id, p_avatar: key }), c.reload),
        }, avatarEl({ name: m.name, avatar: key }, 36)))));
  }
  if (mine === "owner" && !self) {
    const role = el("div", { class: "segs", role: "group", "aria-label": t("Access") },
      ...(["parent", "caregiver"] as const).map((a) => el("button", { type: "button", class: "seg", "aria-pressed": String(theirs === a),
        onclick: () => void run(t("Saved"), () => rpc("set_member", { p_user: m.id, p_role: a, p_perms: a === "caregiver" ? m.perms ?? {} : {} }), c.reload) }, accessLabel(a))));
    out.push(el("div", { class: "gsub" }, t("Access")), role,
      el("p", { class: "muted small" }, theirs === "caregiver"
        ? t("A caregiver can always log, finish what someone else started and fill in missing details. Choose what else they may do:")
        : t("A parent can do everything except change people's access, remove people or delete the household.")));
    if (theirs === "caregiver") {
      for (const p of PERMS) {
        const box = switchInput(m.perms?.[p] ?? PERM_DEFAULT[p]);
        box.addEventListener("change", () => void run(t("Saved"), () => rpc("set_member", { p_user: m.id, p_role: "caregiver", p_perms: { ...m.perms, [p]: box.checked } }), c.reload));
        out.push(switchRow(box, t(PERM_TEXT[p][0]), { sub: t(PERM_TEXT[p][1]) }));
      }
    }
    out.push(el("div", { class: "gsplit" },
      btn(t("Make owner"), () => {
        if (confirm(t("Make {name} the owner? You'll become a parent and only they will be able to change access.", { name: m.name })))
          void run(t("{name} is now the owner", { name: m.name }), () => rpc("transfer_ownership", { p_user: m.id }), c.reload);
      }, "secondary small"),
      btn(t("Remove from household"), () => {
        if (confirm(t("Remove {name} from {household}? They lose access to its log, and their caregiver passes stop working.", { name: m.name, household: c.h.name })))
          void run(t("Removed"), () => rpc("remove_member", { p_user: m.id }), c.reload);
      }, "danger small")));
  } else if (!self) {
    out.push(el("p", { class: "muted small" }, theirs === "owner" ? t("Owns this household.") : mine === "owner" ? "" : t("Only the owner can change people's access.")));
  }
  return out;
}

function personRow(c: HouseholdCtx, m: Member) {
  const a = accessOf(c.h, m.id);
  const head = el("summary", { class: "item person" }, avatarEl(m, 34),
    el("span", { class: "grow" }, m.name, m.role ? el("span", { class: "muted" }, ` · ${m.role}`) : null, m.id === c.me ? el("span", { class: "muted" }, t(" · you")) : null),
    el("span", { class: `badge ${a}` }, accessLabel(a)));
  const d = el("details", { class: "member", open: openMember === m.id }, head, el("div", { class: "memberbody" }, ...memberEditor(c, m)));
  d.addEventListener("toggle", () => { if (d.open) openMember = m.id; else if (openMember === m.id) openMember = null; });
  return d;
}
/** The person whose editor is open, kept across the reload after each change. */
let openMember: string | null = null;

/** Children, tracking and reminders for someone without the settings switch: shown, not changeable. */
function readOnly(card: HTMLElement, c: HouseholdCtx, keep?: (n: Element) => boolean) {
  if (can(c.h, c.me, "settings")) return card;
  card.querySelectorAll("input, select, textarea, button").forEach((n) => { if (!keep?.(n)) (n as HTMLInputElement).disabled = true; });
  card.querySelector(".gcard")?.append(el("p", { class: "muted small locked" }, t("Only the owner, a parent, or someone they allow can change this.")));
  return card;
}

function householdCard(c: HouseholdCtx) {
  const name = textInput(c.h.name, { "aria-label": t("Household name"), required: true });
  const people = el("div", { class: "list" }, ...c.h.caregivers.map((x) => personRow(c, x)));
  const result = el("div", { class: "secret", hidden: true });
  const caregiverOnly = accessOf(c.h, c.me) === "caregiver";
  const inviteAs = (role: "parent" | "caregiver", label: string) => btn(label, async () => {
    try {
      const code = await rpc<string>("create_invite", { p_role: role });
      result.replaceChildren(
        el("div", { class: "copybox" }, el("code", { id: "invite-code" }, code), el("button", { class: "btn secondary small", "data-copy": "#invite-code", type: "button",
          onclick: () => navigator.clipboard?.writeText(code).then(() => toast(t("Copied"))) }, t("Copy"))),
        el("p", { class: "muted small", style: "margin: 8px 0 0" }, t("They enter it in the app (Join a household) or at the top of this page after signing in. It works for 7 days.")));
      result.hidden = false;
    } catch (e) {
      toast((e as Error).message);
    }
  });
  const rename = can(c.h, c.me, "settings") ? inline(t("Rename"), [name], () => run(t("Renamed"), () => rpc("update_household", updateHouseholdArgs(c.h, { name: name.value.trim() })), c.reload)) : null;
  const invites = !can(c.h, c.me, "invite") ? null : caregiverOnly
    ? el("div", { class: "gsplit" }, inviteAs("caregiver", t("Invite a caregiver")))
    : el("div", { class: "gsplit" }, inviteAs("parent", t("Invite a parent")), inviteAs("caregiver", t("Invite a caregiver")));

  const code = textInput("", { placeholder: t("Invite code"), "aria-label": t("Invite code"), maxlength: "12" });
  const leave = el("details", {}, el("summary", {}, t("Join a different household")),
    el("p", { class: "muted small" }, t("You'll leave this household. Its log stays with the others in it.")),
    inline(t("Join"), [code], async () => {
      if (!code.value.trim()) return false;
      if (!confirm(t("Leave {household} and join the household with code {code}?", { household: c.h.name, code: code.value.trim().toUpperCase() }))) return false;
      const me = c.h.caregivers.find((x) => x.id === c.me)?.name ?? t("Me");
      return run(t("You joined the household"), () => rpc("join_household", { p_code: code.value.trim(), p_display_name: me }), c.reload);
    }));
  return section(t("Household"), rename, el("div", { class: "gsub" }, t("People")), people,
    invites, invites ? el("p", { class: "muted small" }, t("A caregiver logs; you choose what else they may do by tapping them above.")) : null, result, leave);
}

function childEditor(c: HouseholdCtx, child: Child & { position?: number }, all: Child[]) {
  const name = textInput(child.name, { "aria-label": t("Name"), required: true });
  const expecting = isExpected(child);
  const born = switchInput(!expecting);
  const birth = dateInput(child.birth_date, { "aria-label": t("Birth date"), max: localDay(new Date()) });
  const due = dateInput(child.due_date, { "aria-label": t("Due date") });
  const birthRow = field(t("Birth date"), birth), dueRow = field(t("Due date"), due);
  const sync = () => { birthRow.hidden = !born.checked; dueRow.hidden = born.checked; };
  born.addEventListener("change", sync);
  sync();
  const ml = numberInput(String(c.h.bottle_ml ?? 120), { "aria-label": t("Bottle size (ml)"), step: "5" });
  if (child.bottle_ml) ml.value = String(child.bottle_ml);
  const active = all.filter((x) => !x.archived);
  const save = el("button", { class: "btn secondary small", type: "submit" }, t("Save"));
  const form = el("form", { class: "editform" },
    field(t("Name"), name), switchRow(born, t("Born")), birthRow, dueRow,
    field(t("Bottle size (ml)"), ml, t("Leave empty to use the household's.")),
    el("div", { class: "row" }, save,
      child.archived
        ? btn(t("Unarchive"), () => void run(t("Unarchived"), () => rpc("save_babies", { p_babies: [babyRow({ ...child, archived: false })] }), c.reload), "secondary small")
        : active.length > 1 ? btn(t("Archive"), () => void run(t("Archived: the log stays"), () => rpc("save_babies", { p_babies: [babyRow({ ...child, archived: true })] }), c.reload), "secondary small") : null,
      active.length > 1 || child.archived ? btn(t("Delete…"), () => {
        const typed = prompt(t("This deletes {name} and every entry logged for them, for everyone in the household. It can't be undone. Type {name} to delete.", { name: child.name }));
        if (typed?.trim() !== child.name) return;
        void run(t("{name} deleted", { name: child.name }), () => rpc("delete_baby", { p_id: child.id }), c.reload);
      }, "danger small") : null));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const row = babyRow({
      ...child, name: name.value.trim() || child.name,
      birth_date: born.checked ? birth.value || null : null,
      due_date: born.checked ? null : due.value || null,
      bottle_ml: ml.valueAsNumber > 0 ? ml.valueAsNumber : undefined,
    });
    await run(t("Saved"), async () => {
      await rpc("save_babies", { p_babies: [row] });
      // expecting a child tracks their movements (trackMovementsIfExpecting)
      if (!born.checked && due.value && !(c.h.categories ?? []).includes("movement")) {
        await rpc("update_household", updateHouseholdArgs(c.h, { categories: [...(c.h.categories ?? []), "movement"] }));
      }
    }, c.reload);
  });
  return el("details", { class: "child", open: all.length === 1 },
    el("summary", {}, el("span", {}, child.name, el("span", { class: "muted small" }, child.archived ? t(" · archived") : expecting ? t(" · due {date}", { date: child.due_date ?? "" }) : child.birth_date ? t(" · born {date}", { date: child.birth_date }) : ""))),
    form);
}

function childrenCard(c: HouseholdCtx) {
  const all = c.h.babies?.length ? c.h.babies : children(c.h);
  const name = textInput("", { placeholder: t("Name"), "aria-label": t("New child's name") });
  const add = inline(t("Add child"), [name], async () => {
    if (!name.value.trim()) return false;
    return run(t("{name} added: set their birth or due date below", { name: name.value.trim() }), () =>
      rpc("save_babies", { p_babies: [babyRow({ id: crypto.randomUUID(), name: name.value.trim(), birth_date: null, position: all.length })] }), c.reload);
  });
  return section(t("Children"), ...all.map((x) => childEditor(c, x, all)), el("div", { class: "gsplit" }, add));
}


let trackingSave: Promise<unknown> = Promise.resolve();

function trackingCard(c: HouseholdCtx) {
  const on = new Set(c.h.categories ?? registry.categories.filter((x) => (x as { defaultEnabled?: boolean }).defaultEnabled).map((x) => x.id));
  const groups: [string, string][] = [["", t("Feeding, diapers, sleep and growth")], ["care", t("Care")], ["health", t("Health")], ["activity", t("Activities")], ["pregnancy", t("Before birth")]];
  const boxes = new Map<string, HTMLInputElement>();
  const groupOf = (x: { id: string; group?: string }) => (x.id === "movement" ? "pregnancy" : x.group ?? "");
  const stash = switchInput(!!(c.h as unknown as Record<string, unknown>).track_milk_stash);
  const bottle = numberInput(String(c.h.bottle_ml ?? 120), { "aria-label": t("Bottle size (ml)"), step: "5" });
  bottle.value = String(c.h.bottle_ml ?? 120);
  // Saves as soon as something changes, like the app's Settings: a short pause gathers quick taps into one save.
  let timer: ReturnType<typeof setTimeout> | undefined;
  const save = () => {
    clearTimeout(timer);
    timer = setTimeout(() => {
      const categories = registry.categories.map((x) => x.id).filter((id) => boxes.get(id)?.checked);
      trackingSave = trackingSave.then(() => run(t("Tracking saved"), () => rpc("update_household", updateHouseholdArgs(c.h, {
        categories, track_milk_stash: stash.checked || undefined, bottle_ml: bottle.valueAsNumber > 0 ? bottle.valueAsNumber : c.h.bottle_ml ?? 120,
      })), c.reload));
    }, 450);
  };
  const sections = groups.map(([g, title]) => {
    const cats = registry.categories.filter((x) => groupOf(x as { id: string; group?: string }) === g);
    if (!cats.length) return null;
    return el("div", { class: "group" }, el("div", { class: "gsub" }, title),
      el("div", { class: "swlist" }, ...cats.map((x) => {
        const box = switchInput(on.has(x.id));
        box.addEventListener("change", save);
        boxes.set(x.id, box);
        const [ic, kind] = categoryIcon(x.id);
        return switchRow(box, t(x.label), { ic, kind });
      })));
  });
  stash.addEventListener("change", save);
  bottle.addEventListener("change", save);
  return section(t("Tracking"),
    el("p", { class: "muted small" }, t("What the household logs. It's the same list in every app.")),
    ...sections,
    el("div", { class: "group" }, el("div", { class: "gsub" }, t("Bottles")),
      el("div", { class: "swlist" },
        el("label", { class: "swrow" }, el("span", { class: "swic feed" }, icon("bottle")), el("span", { class: "swtxt" }, t("Usual bottle size (ml)")), bottle),
        switchRow(stash, t("Track the milk stash (fridge and freezer)"), { ic: "pump", kind: "feed" }))));
}

/**
 * Settings → Reminders: how often feeds and diaper checks are due (household-wide, the same settings the
 * phones use) and whether this browser shows them. The browser shows them only while the app is open.
 */
function remindersCard(c: HouseholdCtx) {
  const r = reminderSettings(c.h);
  const interval = (value: number | null | undefined, label: string) => el("select", { "aria-label": label },
    el("option", { value: "", selected: !value }, t("Off")),
    ...[90, 120, 150, 180, 210, 240, 300, 360].map((m) => el("option", { value: String(m), selected: value === m }, dur(m * 60_000))));
  const feed = interval(r.feed_every_minutes, t("Feed every"));
  const diaper = interval(r.diaper_every_minutes, t("Diaper check every"));
  const margin = el("select", { "aria-label": t("Overdue after") },
    ...[5, 10, 15, 20, 30, 45, 60, 90].map((m) => el("option", { value: String(m), selected: r.overdue_margin_minutes === m }, t("{n} min", { n: m }))));
  const save = () => void run(t("Reminders saved"), () => rpc("update_household", updateHouseholdArgs(c.h, {
    reminders: { ...((c.h as unknown as { reminders?: object }).reminders ?? {}), feed_every_minutes: feed.value ? Number(feed.value) : null,
      diaper_every_minutes: diaper.value ? Number(diaper.value) : null, overdue_margin_minutes: Number(margin.value) },
  })), c.reload);
  for (const x of [feed, diaper, margin]) x.addEventListener("change", save);

  const supported = notificationsSupported();
  const here = switchInput(remindersOn(), supported ? {} : { disabled: "" });
  here.addEventListener("change", async () => {
    const want = here.checked;
    const on = await setRemindersOn(want);
    here.checked = on;
    if (want && !on) toast(Notification.permission === "denied" ? t("Notifications are blocked for this site. Allow them in the browser's settings, then try again.") : t("Notifications weren't allowed"));
  });
  // iPadOS reports itself as a Mac: a touch screen tells them apart.
  const ios = /iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && navigator.maxTouchPoints > 1);
  const homeScreen = document.documentElement.classList.contains("standalone");
  const row = (ic: string, kind: string, label: string, input: Node) =>
    el("label", { class: "swrow" }, el("span", { class: `swic ${kind}` }, icon(ic)), el("span", { class: "swtxt" }, label), input);
  return section(t("Reminders"),
    el("div", { class: "group" }, el("div", { class: "gsub" }, t("For the household")),
      el("div", { class: "swlist" },
        row("bottle", "feed", t("Feed every"), feed),
        row("drop", "diaper", t("Diaper check every"), diaper),
        row("clock", "other", t("Overdue after"), margin))),
    el("div", { class: "group" }, el("div", { class: "gsub" }, t("In this browser")),
      el("div", { class: "swlist" }, switchRow(here, t("Show reminders here"), { ic: "bell", kind: "sleep",
        sub: ios && !homeScreen ? t("On iPhone, add Wee Hours to your Home Screen first, then turn this on there.")
          : !supported ? t("This browser can't show notifications.")
          : ios ? t("While Wee Hours is on screen. iPhone pauses it when you switch apps or lock the phone, so a reminder waits until you're back.")
          : t("While Wee Hours is open, also when it's in the background.") }))),
    el("p", { class: "muted small", style: "margin: 4px 0 0" },
      t("Use your pediatrician's guidance. Reminders go to whoever is on duty, plus a “still going?” nudge when a feed, nap or timer runs long.")));
}

function proCard(c: HouseholdCtx) {
  const a = access(c.entitlement);
  return section(t("Wee Hours Pro"),
    el("div", { class: "prorow" }, icon("sparkle"), el("b", {}, a.label)),
    el("p", { class: "muted small", style: "margin: 8px 0 0" },
      a.pro ? t("Photos, voice, agents and the rest of Pro work for everyone in the household.") : t("Logging always works. Photos and the other Pro features need Wee Hours Pro, which you can buy in the iPhone app for the whole household.")));
}

function homeScreenCard() {
  if (document.documentElement.classList.contains("standalone")) return null;
  return section(t("On your Home Screen"),
    el("p", { class: "muted small", style: "margin: 0" },
      t("Open this site on your phone and add it to the Home Screen: on iPhone, tap Share, then Add to Home Screen; on Android, open Chrome's menu, then Add to Home screen. It opens straight into the log, full screen, like an app.")));
}

/** Settings → Now: what this browser shows on Now (Settings → Timeline on the iPhone). */
function nowCard() {
  const rhythm = switchInput(rhythmOn());
  rhythm.addEventListener("change", () => setRhythmOn(rhythm.checked));
  return section(t("Now"), el("div", { class: "swlist" },
    switchRow(rhythm, t("Today vs yesterday on Now"), { ic: "list", kind: "sleep", sub: t("Two 24-hour ribbons and how today compares so far. For this browser.") })));
}

/** Settings → Simple mode: huge buttons for a grandparent or sitter, left only with a PIN. */
function simpleCard(c: HouseholdCtx) {
  return section(t("Simple mode"),
    el("p", { class: "muted small", style: "margin: 0 0 8px" }, t("A few huge buttons and nothing else, for a grandparent or sitter. A bottle is one tap. Leaving it takes a PIN you choose. For this browser.")),
    el("div", { class: "gsplit" }, btn(t("Set up simple mode"), () => setupSheet(() => void c.reload()), "secondary small")));
}

/** Settings → Language: this browser's choice (the phones follow their own). */
function languageCard(c: HouseholdCtx) {
  return section(t("Language"),
    el("div", { class: "segs", role: "group", "aria-label": t("Language") },
      ...LANGS.map(([l, name]) => el("button", { type: "button", class: "seg", lang: l === "zh" ? "zh-Hans" : l, "aria-pressed": String(getLang() === l),
        onclick: () => { setLang(l); void c.reload(); } }, name))),
    el("p", { class: "muted small", style: "margin: 4px 0 0" }, t("For this browser. Entries look the same to everyone; each person sees them in their own language.")));
}

function accountCard(c: HouseholdCtx) {
  return section(t("Account"),
    el("div", { class: "list" },
      el("div", { class: "item" }, el("span", {}, t("Signed in as")), el("span", { class: "muted" }, c.email)),
      el("a", { class: "item link", href: "/account/" }, el("span", {}, t("Account, AI agents and data")), icon("chevron", "ic chev-r")),
      el("a", { class: "item link", href: "/support/" }, el("span", {}, t("Help and support")), icon("chevron", "ic chev-r"))),
    el("div", { class: "gsplit" }, btn(t("Sign out"), () => void c.signOut(), "secondary small")));
}

export function householdView(c: HouseholdCtx): Node[] {
  const reminders = remindersCard(c);
  return [householdCard(c), readOnly(childrenCard(c), c), youCard(c), languageCard(c), nowCard(), simpleCard(c), readOnly(trackingCard(c), c),
    reminders && readOnly(reminders, c, (n) => n.getAttribute("type") === "checkbox"),   // the switch is this browser's
    proCard(c), homeScreenCard(), accountCard(c)].filter((x): x is HTMLElement => !!x);
}
