// The web log's Household tab (the app's Settings → Household, Children and Tracking) and the first
// run for an account without a household: create one, or join a partner's with an invite code.
// Everything goes through the same RPCs as the phones (Sync.swift): update_household with the whole
// settings object, save_babies / delete_baby for children, create_invite / join_household,
// set_display_name.
import { registry } from "@weehours/core";
import { supabase } from "./supabase.ts";
import {
  access, babyRow, children, isExpected, newHouseholdSettings, updateHouseholdArgs, withRole,
  type Child, type Entitlement, type Household,
} from "./logmodel.ts";
import { btn, el, inline, localDay, numberInput, section, toast } from "./logui.ts";
import { icon } from "./logicons.ts";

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
  const myName = textInput("", { placeholder: "Your name", required: true, autocomplete: "given-name" });
  const baby = textInput("", { placeholder: "Baby's name", required: true });
  const born = el("input", { type: "checkbox", checked: true });
  const date = dateInput(null, { max: localDay(new Date()) });
  const dateLabel = el("span", {}, "Birth date");
  born.addEventListener("change", () => {
    dateLabel.textContent = born.checked ? "Birth date" : "Due date";
    date.max = born.checked ? localDay(new Date()) : "";
    date.min = born.checked ? "" : localDay(new Date());
  });
  const create = el("form", { class: "editform" },
    field("Your name", myName, "How your household sees you."),
    field("Baby's name", baby),
    el("label", { class: "check" }, born, "Already born"),
    el("label", { class: "field" }, dateLabel, date),
    el("button", { class: "btn primary", type: "submit" }, "Create household"));
  create.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const id = crypto.randomUUID(), babyId = crypto.randomUUID();
    const name = `${baby.value.trim()}'s family`;
    await run("Household created", async () => {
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

  const code = textInput("", { placeholder: "Invite code", required: true, autocapitalize: "characters", maxlength: "12" });
  const joinName = textInput("", { placeholder: "Your name", required: true, autocomplete: "given-name" });
  const join = el("form", { class: "editform" },
    field("Invite code", code, "Your partner makes one in Settings → Household → Invite, in the app or here."),
    field("Your name", joinName),
    el("button", { class: "btn primary", type: "submit" }, "Join household"));
  join.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    await run("You joined the household", () => rpc("join_household", { p_code: code.value.trim(), p_display_name: joinName.value.trim() }), opts.reload);
  });

  return [
    el("header", { class: "apphead" }, el("div", { class: "apphead-title" }, el("h1", {}, "Welcome"), el("div", { class: "muted small" }, opts.email))),
    el("div", { class: "tabbody" },
      section("Start a household", el("p", { class: "muted small" }, "For you and your baby. You can invite a partner or caregiver afterwards."), create),
      section("Or join one", el("p", { class: "muted small" }, "Someone already logs for your baby? Join them with their invite code."), join)),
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
  const name = textInput(mine?.name ?? "", { "aria-label": "Your name", required: true });
  const role = textInput(mine?.role ?? "", { "aria-label": "Your role", placeholder: "Mom, Dad, Nanny… (optional)" });
  const form = el("form", { class: "editform" }, field("Your name", name), field("Role", role, "Shown next to your name."),
    el("button", { class: "btn secondary small", type: "submit" }, "Save"));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    await run("Saved", async () => {
      await rpc("set_display_name", { p_name: name.value.trim() });
      await rpc("update_household", updateHouseholdArgs(c.h, { caregivers: withRole(c.h, c.me, name.value.trim(), role.value) }));
    }, c.reload);
  });
  return section("You", form);
}

function householdCard(c: HouseholdCtx) {
  const name = textInput(c.h.name, { "aria-label": "Household name", required: true });
  const people = el("div", { class: "list" }, ...c.h.caregivers.map((x) =>
    el("div", { class: "item" }, el("span", {}, x.name, x.role ? el("span", { class: "muted" }, ` (${x.role})`) : null, x.id === c.me ? el("span", { class: "muted" }, " · you") : null))));
  const result = el("div", { class: "secret", hidden: true });
  const invite = btn("Create invite code", async () => {
    try {
      const code = await rpc<string>("create_invite");
      result.replaceChildren(
        el("div", { class: "copybox" }, el("code", { id: "invite-code" }, code), el("button", { class: "btn secondary small", "data-copy": "#invite-code", type: "button",
          onclick: () => navigator.clipboard?.writeText(code).then(() => toast("Copied")) }, "Copy")),
        el("p", { class: "muted small", style: "margin: 8px 0 0" }, "They enter it in the app (Join a household) or at the top of this page after signing in. It works for 7 days."));
      result.hidden = false;
    } catch (e) {
      toast((e as Error).message);
    }
  });
  const rename = inline("Rename", [name], () => run("Renamed", () => rpc("update_household", updateHouseholdArgs(c.h, { name: name.value.trim() })), c.reload));

  const code = textInput("", { placeholder: "Invite code", "aria-label": "Invite code", maxlength: "12" });
  const leave = el("details", {}, el("summary", {}, "Join a different household"),
    el("p", { class: "muted small" }, "You'll leave this household. Its log stays with the others in it."),
    inline("Join", [code], async () => {
      if (!code.value.trim()) return false;
      if (!confirm(`Leave ${c.h.name} and join the household with code ${code.value.trim().toUpperCase()}?`)) return false;
      const me = c.h.caregivers.find((x) => x.id === c.me)?.name ?? "Me";
      return run("You joined the household", () => rpc("join_household", { p_code: code.value.trim(), p_display_name: me }), c.reload);
    }));
  return section("Household", rename, el("div", { class: "gsub" }, "Caregivers"), people,
    el("div", { class: "gsplit" }, invite), result, leave);
}

function childEditor(c: HouseholdCtx, child: Child & { position?: number }, all: Child[]) {
  const name = textInput(child.name, { "aria-label": "Name", required: true });
  const expecting = isExpected(child);
  const born = el("input", { type: "checkbox", checked: !expecting });
  const birth = dateInput(child.birth_date, { "aria-label": "Birth date", max: localDay(new Date()) });
  const due = dateInput(child.due_date, { "aria-label": "Due date" });
  const birthRow = field("Birth date", birth), dueRow = field("Due date", due);
  const sync = () => { birthRow.hidden = !born.checked; dueRow.hidden = born.checked; };
  born.addEventListener("change", sync);
  sync();
  const ml = numberInput(String(c.h.bottle_ml ?? 120), { "aria-label": "Bottle size (ml)", step: "5" });
  if (child.bottle_ml) ml.value = String(child.bottle_ml);
  const active = all.filter((x) => !x.archived);
  const save = el("button", { class: "btn secondary small", type: "submit" }, "Save");
  const form = el("form", { class: "editform" },
    field("Name", name), el("label", { class: "check" }, born, "Born"), birthRow, dueRow,
    field("Bottle size (ml)", ml, "Leave empty to use the household's."),
    el("div", { class: "row" }, save,
      child.archived
        ? btn("Unarchive", () => void run("Unarchived", () => rpc("save_babies", { p_babies: [babyRow({ ...child, archived: false })] }), c.reload), "secondary small")
        : active.length > 1 ? btn("Archive", () => void run("Archived: the log stays", () => rpc("save_babies", { p_babies: [babyRow({ ...child, archived: true })] }), c.reload), "secondary small") : null,
      active.length > 1 || child.archived ? btn("Delete…", () => {
        const typed = prompt(`This deletes ${child.name} and every entry logged for them, for everyone in the household. It can't be undone. Type ${child.name} to delete.`);
        if (typed?.trim() !== child.name) return;
        void run(`${child.name} deleted`, () => rpc("delete_baby", { p_id: child.id }), c.reload);
      }, "danger small") : null));
  form.addEventListener("submit", async (ev) => {
    ev.preventDefault();
    const row = babyRow({
      ...child, name: name.value.trim() || child.name,
      birth_date: born.checked ? birth.value || null : null,
      due_date: born.checked ? null : due.value || null,
      bottle_ml: ml.valueAsNumber > 0 ? ml.valueAsNumber : undefined,
    });
    await run("Saved", async () => {
      await rpc("save_babies", { p_babies: [row] });
      // expecting a child tracks their movements (trackMovementsIfExpecting)
      if (!born.checked && due.value && !(c.h.categories ?? []).includes("movement")) {
        await rpc("update_household", updateHouseholdArgs(c.h, { categories: [...(c.h.categories ?? []), "movement"] }));
      }
    }, c.reload);
  });
  return el("details", { class: "child", open: all.length === 1 },
    el("summary", {}, el("span", {}, child.name, el("span", { class: "muted small" }, child.archived ? " · archived" : expecting ? ` · due ${child.due_date}` : child.birth_date ? ` · born ${child.birth_date}` : ""))),
    form);
}

function childrenCard(c: HouseholdCtx) {
  const all = c.h.babies?.length ? c.h.babies : children(c.h);
  const name = textInput("", { placeholder: "Name", "aria-label": "New child's name" });
  const add = inline("Add child", [name], async () => {
    if (!name.value.trim()) return false;
    return run(`${name.value.trim()} added: set their birth or due date below`, () =>
      rpc("save_babies", { p_babies: [babyRow({ id: crypto.randomUUID(), name: name.value.trim(), birth_date: null, position: all.length })] }), c.reload);
  });
  return section("Children", ...all.map((x) => childEditor(c, x, all)), el("div", { class: "gsplit" }, add));
}

function trackingCard(c: HouseholdCtx) {
  const on = new Set(c.h.categories ?? registry.categories.filter((x) => (x as { defaultEnabled?: boolean }).defaultEnabled).map((x) => x.id));
  const groups: [string, string][] = [["", "Feeding, diapers, sleep and growth"], ["care", "Care"], ["health", "Health"], ["activity", "Activities"], ["pregnancy", "Before birth"]];
  const boxes = new Map<string, HTMLInputElement>();
  const groupOf = (x: { id: string; group?: string }) => (x.id === "movement" ? "pregnancy" : x.group ?? "");
  const sections = groups.map(([g, title]) => {
    const cats = registry.categories.filter((x) => groupOf(x as { id: string; group?: string }) === g);
    if (!cats.length) return null;
    return el("div", { class: "group" }, el("div", { class: "gsub" }, title),
      el("div", { class: "checks-grid" }, ...cats.map((x) => {
        const box = el("input", { type: "checkbox", checked: on.has(x.id) });
        boxes.set(x.id, box);
        return el("label", { class: "check" }, box, x.label);
      })));
  });
  const stash = el("input", { type: "checkbox", checked: !!(c.h as unknown as Record<string, unknown>).track_milk_stash });
  const bottle = numberInput(String(c.h.bottle_ml ?? 120), { "aria-label": "Bottle size (ml)", step: "5" });
  bottle.value = String(c.h.bottle_ml ?? 120);
  const save = btn("Save tracking", () => {
    const categories = registry.categories.map((x) => x.id).filter((id) => boxes.get(id)?.checked);
    void run("Tracking saved", () => rpc("update_household", updateHouseholdArgs(c.h, {
      categories, track_milk_stash: stash.checked || undefined, bottle_ml: bottle.valueAsNumber > 0 ? bottle.valueAsNumber : c.h.bottle_ml ?? 120,
    })), c.reload);
  }, "primary small");
  return section("Tracking",
    el("p", { class: "muted small" }, "What the household logs. It's the same list in every app."),
    ...sections,
    el("div", { class: "group" }, el("div", { class: "gsub" }, "Bottles"),
      field("Usual bottle size (ml)", bottle),
      el("label", { class: "check" }, stash, "Track the milk stash (fridge and freezer)")),
    el("div", { class: "gsplit" }, save));
}

function proCard(c: HouseholdCtx) {
  const a = access(c.entitlement);
  return section("Wee Hours Pro",
    el("div", { class: "prorow" }, icon("sparkle"), el("b", {}, a.label)),
    el("p", { class: "muted small", style: "margin: 8px 0 0" },
      a.pro ? "Photos, voice, agents and the rest of Pro work for everyone in the household." : "Logging always works. Photos and the other Pro features need Wee Hours Pro, which you can buy in the iPhone app for the whole household."));
}

function homeScreenCard() {
  if (document.documentElement.classList.contains("standalone")) return null;
  return section("On your Home Screen",
    el("p", { class: "muted small", style: "margin: 0" },
      "Open this site on your phone and add it to the Home Screen: on iPhone, tap Share, then Add to Home Screen; on Android, open Chrome's menu, then Add to Home screen. It opens straight into the log, full screen, like an app."));
}

function accountCard(c: HouseholdCtx) {
  return section("Account",
    el("div", { class: "list" },
      el("div", { class: "item" }, el("span", {}, "Signed in as"), el("span", { class: "muted" }, c.email)),
      el("a", { class: "item link", href: "/account/" }, el("span", {}, "Account, AI agents and data"), icon("chevron", "ic chev-r")),
      el("a", { class: "item link", href: "/support/" }, el("span", {}, "Help and support"), icon("chevron", "ic chev-r"))),
    el("div", { class: "gsplit" }, btn("Sign out", () => void c.signOut(), "secondary small")));
}

export function householdView(c: HouseholdCtx): Node[] {
  return [householdCard(c), childrenCard(c), youCard(c), trackingCard(c), proCard(c), homeScreenCard(), accountCard(c)].filter((x): x is HTMLElement => !!x);
}
