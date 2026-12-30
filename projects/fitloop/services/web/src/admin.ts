import { currentSession, el, signInView, spinner, supabase } from "./supabase.ts";

interface AdminOverview {
  generated_at: string;
  window_days: number;
  users: { total: number; new_7d: number; new_30d: number; dau: number; wau: number; mau: number; returning_30d: number; admins: number };
  monetization: {
    paying_users: number;
    pro_users: number;
    stripe: { active_annual: number; active_lifetime: number; customers: number };
    app_store: { active_annual: number; active_lifetime: number; sandbox_active: number; revoked: number };
    play: { active_annual: number; active_lifetime: number; revoked: number };
    grants: { active: number; total: number };
    billing_events_30d: number;
    recent_billing_events: Array<{ id: string; user_id: string | null; email: string | null; type: string; received_at: string }>;
  };
  plans: { total_versions: number; versions_30d: number; users_with_plan: number };
  checkins: {
    total: number;
    last_7d: number;
    last_30d: number;
    users_30d: number;
    by_kind_30d: Array<{ kind: string; count: number }>;
    by_status_30d: Array<{ status: string; count: number }>;
    by_source_30d: Array<{ source: string; count: number }>;
  };
  feedback: { total: number; open: number; addressed: number; created_30d: number; addressed_30d: number };
  vitals: { total: number; last_30d: number; users_with_vitals: number; by_source: Array<{ source: string; count: number }>; top_metrics: Array<{ metric: string; count: number }> };
  photos: { total: number; last_30d: number; users_with_photos: number };
  devices: {
    glasses_total: number;
    glasses_active_30d: number;
    users_with_glasses: number;
    agent_tokens_total: number;
    agent_tokens_active_30d: number;
    users_with_agent_tokens: number;
    pairings_30d: number;
    live_hr_users_30d: number;
  };
  funnel: {
    total_users: number;
    with_profile: number;
    with_plan: number;
    with_checkin: number;
    with_feedback_or_vitals: number;
    with_glasses_or_token: number;
    pro_users: number;
  };
  daily: Array<{ day: string; active_users: number; new_users: number; checkins: number; plans_published: number; feedback_created: number }>;
  derived: {
    est_arr_usd: number;
    est_mrr_usd: number;
    est_lifetime_gross_usd: number;
    conversion_pct: number;
    pro_share_pct: number;
    stickiness_pct: number;
    wau_mau_pct: number;
    feedback_response_rate_pct: number;
    avg_versions_per_user: number;
    avg_checkins_per_active_user_30d: number;
    list_prices_usd: { annual: number; lifetime: number };
  };
}

interface AdminUserRow {
  user_id: string;
  email: string | null;
  is_admin: boolean;
  plan_tier: string;
  plan_source: string | null;
  plan_expires_at: string | null;
  is_paying: boolean;
  first_seen_at: string | null;
  last_active_at: string | null;
  timezone: string | null;
  plan_versions: number;
  latest_plan_at: string | null;
  checkins_total: number;
  checkins_30d: number;
  feedback_total: number;
  feedback_open: number;
  vitals_30d: number;
  photos_total: number;
  glasses_paired: number;
  agent_tokens: number;
}

interface AdminUserDetail {
  user: {
    user_id: string;
    email: string | null;
    created_at: string | null;
    last_sign_in_at: string | null;
    timezone: string | null;
    is_admin: boolean;
    admin_note: string | null;
    admin_granted_at: string | null;
    plan_tier: string;
    plan_source: string | null;
    plan_expires_at: string | null;
  };
  purchases: Array<{
    source: string;
    product: string;
    tier: string;
    environment: string;
    expires_at: string | null;
    revoked_at: string | null;
    signed_at: string;
  }>;
  pro_grant: { until: string | null; note: string | null; granted_at: string } | null;
  counts: {
    plan_versions: number;
    checkins_total: number;
    checkins_30d: number;
    feedback_open: number;
    feedback_addressed: number;
    vitals_total: number;
    photos_total: number;
    glasses_paired: number;
    agent_tokens: number;
  };
  plans: Array<{ version: number; starts_on: string; change_note: string; published_by: string; published_at: string }>;
  devices: Array<{ label: string; created_at: string; last_used_at: string | null }>;
  access_tokens: Array<{ name: string; created_at: string; last_used_at: string | null }>;
  recent_billing_events: Array<{ id: string; type: string; received_at: string }>;
}

type DailyMetric = "active_users" | "new_users" | "checkins" | "plans_published" | "feedback_created";

const root = document.getElementById("app")!;
const state = {
  days: 30,
  metric: "active_users" as DailyMetric,
  overview: null as AdminOverview | null,
  users: [] as AdminUserRow[],
  search: "",
  filter: "all",
  sortKey: "last_active_at" as keyof AdminUserRow,
  sortDir: -1,
};

const fmtInt = (n: number | null | undefined) => Number(n ?? 0).toLocaleString();
const fmtUsd = (n: number | null | undefined) =>
  "$" + Number(n ?? 0).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const fmtDate = (s: string | null | undefined) => {
  if (!s) return "—";
  const d = new Date(s);
  return Number.isNaN(d.getTime()) ? String(s) : d.toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
};
const fmtRel = (s: string | null | undefined) => {
  if (!s) return "—";
  const ms = Date.now() - Date.parse(s);
  if (Number.isNaN(ms)) return "—";
  if (ms < 60_000) return "just now";
  if (ms < 3_600_000) return `${Math.round(ms / 60_000)}m ago`;
  if (ms < 86_400_000) return `${Math.round(ms / 3_600_000)}h ago`;
  if (ms < 86_400_000 * 30) return `${Math.round(ms / 86_400_000)}d ago`;
  return fmtDate(s);
};

async function adminFetch<T>(path: string): Promise<{ ok: boolean; status: number; body: T }> {
  const session = await currentSession();
  const res = await fetch(path, {
    headers: session ? { Authorization: `Bearer ${session.access_token}` } : {},
  });
  const body = (await res.json().catch(() => ({}))) as T;
  return { ok: res.ok, status: res.status, body };
}

function sourceLabel(src: string | null): string {
  if (src === "app_store") return "App Store";
  if (src === "stripe") return "Stripe";
  if (src === "play") return "Play";
  if (src === "grant") return "Grant";
  return src ?? "";
}

function planBadges(tier: string, source: string | null, isAdmin: boolean): DocumentFragment {
  const frag = document.createDocumentFragment();
  if (!tier || tier === "free") {
    frag.append(el("span", { class: "admin-pill free" }, "Free"));
  } else if (source === "grant") {
    frag.append(el("span", { class: "admin-pill grant" }, "Pro · Grant"));
  } else {
    const label = `${tier === "lifetime" ? "Lifetime" : "Annual"}${source ? ` · ${sourceLabel(source)}` : ""}`;
    frag.append(el("span", { class: "admin-pill pro" }, label));
  }
  if (isAdmin) {
    frag.append(" ", el("span", { class: "admin-pill admin" }, "Admin"));
  }
  return frag;
}

function kpiCard(label: string, val: string, sub: string) {
  return el(
    "div",
    { class: "admin-card admin-kpi" },
    el("span", { class: "admin-kpi-label" }, label),
    el("span", { class: "admin-kpi-val" }, val),
    el("span", { class: "admin-kpi-sub" }, sub),
  );
}

function kvRow(label: string, desc: string, val: string) {
  return el(
    "div",
    { class: "admin-kv" },
    el("div", { class: "admin-kv-k" }, label, desc ? el("small", {}, desc) : null),
    el("div", { class: "admin-kv-v" }, val),
  );
}

function buildDailySvg(ov: AdminOverview, metric: DailyMetric): HTMLElement {
  const rows = ov.daily ?? [];
  const box = el("div", { class: "admin-chart-box" });
  if (!rows.length) {
    box.append(el("p", { class: "muted small" }, "No daily data in this window."));
    return box;
  }
  const vals = rows.map((r) => Number(r[metric] ?? 0));
  const max = Math.max(1, ...vals);
  const sum = vals.reduce((a, b) => a + b, 0);
  const W = 680;
  const H = 180;
  const padL = 34;
  const padR = 10;
  const padT = 14;
  const padB = 26;
  const plotW = W - padL - padR;
  const plotH = H - padT - padB;
  const gap = rows.length > 45 ? 1.5 : 3;
  const bw = Math.max(2, (plotW - gap * (rows.length - 1)) / rows.length);

  const grid = [0, 0.5, 1]
    .map((t) => {
      const y = (padT + plotH * (1 - t)).toFixed(1);
      const label = Math.round(max * t);
      return `<line x1="${padL}" y1="${y}" x2="${W - padR}" y2="${y}" stroke="var(--line)" stroke-dasharray="3 3"/>` +
        `<text x="${padL - 6}" y="${Number(y) + 3}" text-anchor="end" fill="var(--muted)" font-size="10">${label}</text>`;
    })
    .join("");

  const bars = rows
    .map((r, i) => {
      const v = vals[i];
      const h = Math.max(v > 0 ? 3 : 0, (v / max) * plotH);
      const x = (padL + i * (bw + gap)).toFixed(1);
      const y = (padT + plotH - h).toFixed(1);
      return `<rect x="${x}" y="${y}" width="${bw.toFixed(1)}" height="${h.toFixed(1)}" rx="2" fill="var(--accent)"><title>${r.day}: ${v}</title></rect>`;
    })
    .join("");

  const step = Math.max(1, Math.floor(rows.length / 5));
  const labels = rows
    .map((r, i) => {
      if (i !== 0 && i !== rows.length - 1 && i % step !== 0) return "";
      const x = (padL + i * (bw + gap) + bw / 2).toFixed(1);
      return `<text x="${x}" y="${H - 6}" text-anchor="middle" fill="var(--muted)" font-size="10">${r.day.slice(5)}</text>`;
    })
    .join("");

  box.innerHTML = `<svg viewBox="0 0 ${W} ${H}" role="img" aria-label="Daily activity chart">${grid}${bars}${labels}</svg>`;
  const titles: Record<DailyMetric, string> = {
    active_users: "Daily active users",
    new_users: "New FitLoop users",
    checkins: "Check-ins logged",
    plans_published: "Plans published",
    feedback_created: "Feedback notes",
  };
  const legend = el(
    "div",
    { class: "admin-chart-legend" },
    el("span", {}, titles[metric]),
    el("span", {}, "Peak: ", el("b", {}, fmtInt(max))),
    metric === "active_users"
      ? el("span", {}, "Latest day: ", el("b", {}, fmtInt(vals[vals.length - 1])))
      : el("span", {}, "Window total: ", el("b", {}, fmtInt(sum))),
  );
  const wrap = el("div", {}, box, legend);
  return wrap;
}

function filteredUsers(): AdminUserRow[] {
  const q = state.search.trim().toLowerCase();
  const now = Date.now();
  const list = state.users.filter((u) => {
    if (q && !(u.email ?? "").toLowerCase().includes(q) && !u.user_id.toLowerCase().includes(q)) return false;
    if (state.filter === "paying" && !u.is_paying) return false;
    if (state.filter === "pro" && u.plan_tier === "free") return false;
    if (state.filter === "free" && u.plan_tier !== "free") return false;
    if (state.filter === "active7" && (!u.last_active_at || now - Date.parse(u.last_active_at) > 7 * 86_400_000)) return false;
    if (state.filter === "with_plan" && u.plan_versions <= 0) return false;
    if (state.filter === "with_glasses" && u.glasses_paired <= 0) return false;
    if (state.filter === "admins" && !u.is_admin) return false;
    return true;
  });
  const k = state.sortKey;
  const dir = state.sortDir;
  list.sort((a, b) => {
    const av = a[k];
    const bv = b[k];
    if (k === "email" || k === "plan_tier") return String(av ?? "").localeCompare(String(bv ?? "")) * dir;
    if (k === "last_active_at") return ((Date.parse(String(av ?? 0)) || 0) - (Date.parse(String(bv ?? 0)) || 0)) * dir;
    return (Number(av ?? 0) - Number(bv ?? 0)) * dir;
  });
  return list;
}

function exportCsv(rows: AdminUserRow[]) {
  const cols: (keyof AdminUserRow)[] = [
    "user_id", "email", "is_admin", "plan_tier", "plan_source", "is_paying", "first_seen_at", "last_active_at",
    "timezone", "plan_versions", "checkins_30d", "checkins_total", "feedback_open", "vitals_30d", "photos_total",
    "glasses_paired", "agent_tokens",
  ];
  const cell = (v: unknown) => {
    const s = v == null ? "" : String(v);
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  const csv = [cols.join(","), ...rows.map((r) => cols.map((c) => cell(r[c])).join(","))].join("\n");
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8" });
  const a = document.createElement("a");
  a.href = URL.createObjectURL(blob);
  a.download = `fitloop-users-${new Date().toISOString().slice(0, 10)}.csv`;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 1000);
}

let modalEl: HTMLDialogElement | null = null;

function ensureModal(): HTMLDialogElement {
  if (modalEl) return modalEl;
  modalEl = el("dialog", { class: "admin-modal" }) as HTMLDialogElement;
  modalEl.addEventListener("click", (e) => {
    if (e.target === modalEl) modalEl?.close();
  });
  document.body.append(modalEl);
  return modalEl;
}

async function openUserModal(uid: string) {
  const dlg = ensureModal();
  const body = el("div", { class: "admin-modal-body" }, spinner());
  const head = el(
    "div",
    { class: "admin-modal-head" },
    el("div", {}, el("h3", {}, "Loading…"), el("div", { class: "muted small mono" }, uid)),
    el("button", { class: "btn", type: "button", onclick: () => dlg.close() }, "Close"),
  );
  dlg.replaceChildren(head, body);
  dlg.showModal();

  const res = await adminFetch<AdminUserDetail & { error?: string }>(`/api/admin/users/${encodeURIComponent(uid)}`);
  if (!res.ok) {
    body.replaceChildren(el("p", { class: "error" }, res.body.error ?? `Failed (${res.status})`));
    return;
  }
  const d = res.body;
  const u = d.user;
  const c = d.counts;
  head.querySelector("h3")!.textContent = u.email ?? u.user_id;

  const chips = el(
    "div",
    { class: "admin-chips" },
    ...[
      ["Plan versions", fmtInt(c.plan_versions)],
      ["Check-ins 30d", fmtInt(c.checkins_30d)],
      ["Check-ins all", fmtInt(c.checkins_total)],
      ["Feedback open", `${fmtInt(c.feedback_open)} / ${fmtInt(c.feedback_addressed)} done`],
      ["Vitals", fmtInt(c.vitals_total)],
      ["Photos", fmtInt(c.photos_total)],
      ["Glasses paired", fmtInt(c.glasses_paired)],
      ["Agent tokens", fmtInt(c.agent_tokens)],
    ].map(([lbl, v]) => el("div", { class: "admin-chip" }, el("b", {}, v), el("span", {}, lbl))),
  );

  const meta = el("div", { class: "admin-modal-sec row" });
  meta.append(planBadges(u.plan_tier, u.plan_source, u.is_admin));
  if (u.plan_expires_at) meta.append(el("span", { class: "admin-tag" }, `Expires ${fmtDate(u.plan_expires_at)}`));
  if (u.timezone) meta.append(el("span", { class: "admin-tag" }, u.timezone));
  meta.append(el("span", { class: "admin-tag" }, `Signed in ${fmtRel(u.last_sign_in_at)}`));

  const sections: HTMLElement[] = [
    meta,
    el("div", { class: "admin-modal-sec" }, el("h4", {}, "Usage summary"), chips),
  ];

  if (d.plans.length) {
    const tbl = el(
      "table",
      { class: "admin-tbl" },
      el("thead", {}, el("tr", {}, el("th", {}, "Ver"), el("th", {}, "Starts"), el("th", {}, "By"), el("th", {}, "Note"))),
      el(
        "tbody",
        {},
        ...d.plans.map((p) =>
          el("tr", {}, el("td", {}, `v${p.version}`), el("td", {}, p.starts_on), el("td", {}, p.published_by), el("td", {}, p.change_note || "—")),
        ),
      ),
    );
    sections.push(el("div", { class: "admin-modal-sec" }, el("h4", {}, `Recent plans (${d.plans.length})`), el("div", { class: "admin-table-wrap" }, tbl)));
  }

  if (d.purchases.length) {
    const tbl = el(
      "table",
      { class: "admin-tbl" },
      el("thead", {}, el("tr", {}, el("th", {}, "Store"), el("th", {}, "Product"), el("th", {}, "Env"), el("th", {}, "Status"))),
      el(
        "tbody",
        {},
        ...d.purchases.map((p) =>
          el(
            "tr",
            {},
            el("td", {}, sourceLabel(p.source)),
            el("td", {}, p.product),
            el("td", {}, p.environment),
            el("td", {}, p.revoked_at ? "Revoked" : p.tier === "lifetime" ? "Lifetime" : `Until ${fmtDate(p.expires_at)}`),
          ),
        ),
      ),
    );
    sections.push(el("div", { class: "admin-modal-sec" }, el("h4", {}, "Purchases"), el("div", { class: "admin-table-wrap" }, tbl)));
  }

  if (d.devices.length || d.access_tokens.length) {
    const items = [
      ...d.devices.map((x) => `Glasses "${x.label}" · last used ${fmtRel(x.last_used_at)}`),
      ...d.access_tokens.map((x) => `Agent token "${x.name}" · last used ${fmtRel(x.last_used_at)}`),
    ];
    sections.push(
      el(
        "div",
        { class: "admin-modal-sec" },
        el("h4", {}, "Connected devices & agent tokens"),
        el("ul", { class: "list" }, ...items.map((txt) => el("li", { class: "small" }, txt))),
      ),
    );
  }

  if (d.pro_grant) {
    sections.push(
      el(
        "div",
        { class: "admin-modal-sec" },
        el("h4", {}, "CLI Pro grant"),
        el(
          "p",
          { class: "muted small" },
          `Granted ${fmtDate(d.pro_grant.granted_at)}${d.pro_grant.until ? ` · until ${fmtDate(d.pro_grant.until)}` : " · permanent"}${d.pro_grant.note ? ` · ${d.pro_grant.note}` : ""}`,
        ),
      ),
    );
  }

  body.replaceChildren(...sections);
}

function renderDashboard() {
  const ov = state.overview!;
  const u = ov.users;
  const m = ov.monetization;
  const d = ov.derived;

  // Header
  const winSeg = el(
    "div",
    { class: "admin-seg", role: "group", "aria-label": "Time window" },
    ...[7, 30, 90].map((days) =>
      el(
        "button",
        {
          type: "button",
          class: state.days === days ? "active" : "",
          onclick: () => {
            state.days = days;
            void loadData();
          },
        },
        `${days}d`,
      ),
    ),
  );
  const head = el(
    "div",
    { class: "admin-head" },
    el(
      "div",
      {},
      el("h1", {}, "FitLoop Admin"),
      el(
        "p",
        { class: "muted small", style: "margin:4px 0 0" },
        `Last ${ov.window_days} days · updated ${new Date(ov.generated_at).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}`,
      ),
    ),
    el("div", { class: "admin-controls" }, winSeg, el("button", { class: "btn", type: "button", onclick: () => void loadData() }, "Refresh")),
  );

  // KPI rows
  const kpi1 = el(
    "section",
    { class: "admin-kpis" },
    kpiCard("FitLoop users", fmtInt(u.total), `+${fmtInt(u.new_7d)} in 7d · +${fmtInt(u.new_30d)} in 30d`),
    kpiCard("DAU / WAU / MAU", `${fmtInt(u.dau)} / ${fmtInt(u.wau)} / ${fmtInt(u.mau)}`, `${d.stickiness_pct}% DAU/MAU · ${fmtInt(u.returning_30d)} returning`),
    kpiCard("Paying / Pro users", `${fmtInt(m.paying_users)} / ${fmtInt(m.pro_users)}`, `${d.conversion_pct}% paid · ${d.pro_share_pct}% total Pro`),
    kpiCard("Est. ARR + Lifetime", fmtUsd(d.est_arr_usd), `${fmtUsd(d.est_mrr_usd)}/mo MRR · ${fmtUsd(d.est_lifetime_gross_usd)} lifetime`),
  );

  const kpi2 = el(
    "section",
    { class: "admin-kpis" },
    kpiCard("Plans published", fmtInt(ov.plans.total_versions), `${fmtInt(ov.plans.users_with_plan)} users · ${fmtInt(ov.plans.versions_30d)} in 30d · ${d.avg_versions_per_user} avg`),
    kpiCard("Check-ins (30d)", fmtInt(ov.checkins.last_30d), `${fmtInt(ov.checkins.last_7d)} in 7d · ${d.avg_checkins_per_active_user_30d}/active user`),
    kpiCard("Agent feedback loop", `${d.feedback_response_rate_pct}%`, `${fmtInt(ov.feedback.addressed)} addressed · ${fmtInt(ov.feedback.open)} open`),
    kpiCard("Glasses & agents", `${fmtInt(ov.devices.glasses_active_30d)} / ${fmtInt(ov.devices.agent_tokens_active_30d)}`, `active 30d · ${fmtInt(ov.devices.live_hr_users_30d)} live HR users`),
  );

  // Daily chart card
  const chartContainer = el("div", {}, buildDailySvg(ov, state.metric));
  const metricButtons: Array<[DailyMetric, string]> = [
    ["active_users", "Active users"],
    ["new_users", "New users"],
    ["checkins", "Check-ins"],
    ["plans_published", "Plans"],
    ["feedback_created", "Feedback"],
  ];
  const metricSeg = el(
    "div",
    { class: "admin-seg", role: "group", "aria-label": "Chart metric" },
    ...metricButtons.map(([key, label]) =>
      el(
        "button",
        {
          type: "button",
          class: state.metric === key ? "active" : "",
          onclick: (e) => {
            state.metric = key;
            metricSeg.querySelectorAll("button").forEach((b) => b.classList.toggle("active", b === e.currentTarget));
            chartContainer.replaceChildren(buildDailySvg(ov, key));
          },
        },
        label,
      ),
    ),
  );
  const chartCard = el(
    "section",
    { class: "admin-card" },
    el("div", { class: "admin-chart-head" }, el("h2", { style: "margin:0" }, "Daily activity"), metricSeg),
    chartContainer,
  );

  // Monetization + Funnel
  const monCard = el(
    "section",
    { class: "admin-card" },
    el("h2", {}, "Monetization & Pro mix", el("span", { class: "admin-tag" }, `${fmtInt(m.paying_users)} paying · ${fmtInt(m.pro_users)} Pro`)),
    kvRow("Stripe Annual / Lifetime", `${fmtInt(m.stripe.customers)} Stripe customers`, `${fmtInt(m.stripe.active_annual)} / ${fmtInt(m.stripe.active_lifetime)}`),
    kvRow("App Store Annual / Lifetime", "Active iOS StoreKit 2 production", `${fmtInt(m.app_store.active_annual)} / ${fmtInt(m.app_store.active_lifetime)}`),
    kvRow("App Store Sandbox / Revoked", "Excluded from revenue totals", `${fmtInt(m.app_store.sandbox_active)} / ${fmtInt(m.app_store.revoked)}`),
    kvRow("Google Play Annual / Lifetime", `Revoked: ${fmtInt(m.play.revoked)}`, `${fmtInt(m.play.active_annual)} / ${fmtInt(m.play.active_lifetime)}`),
    kvRow("CLI Pro Grants", `Active / total grants (pro_grants)`, `${fmtInt(m.grants.active)} / ${fmtInt(m.grants.total)}`),
    kvRow("Billing events (30d)", "Stripe & App Store webhooks logged", fmtInt(m.billing_events_30d)),
    el(
      "p",
      { class: "muted tiny", style: "margin:10px 0 0" },
      `Revenue estimates multiply active production rows by US list prices (${fmtUsd(d.list_prices_usd.annual)}/yr, ${fmtUsd(d.list_prices_usd.lifetime)} lifetime). Check Stripe, App Store Connect, and Play Console for net payouts.`,
    ),
  );

  const f = ov.funnel;
  const fBase = Math.max(1, f.total_users);
  const funnelSteps: Array<[string, number]> = [
    ["FitLoop users", f.total_users],
    ["Saved profile / settings", f.with_profile],
    ["Published a plan", f.with_plan],
    ["Logged a check-in", f.with_checkin],
    ["Feedback or Health vitals", f.with_feedback_or_vitals],
    ["Paired glasses or agent token", f.with_glasses_or_token],
    ["Active Pro (paid or granted)", f.pro_users],
  ];
  const funnelCard = el(
    "section",
    { class: "admin-card" },
    el("h2", {}, "Activation funnel", el("span", { class: "admin-tag" }, "All-time FitLoop users")),
    ...funnelSteps.map(([label, val]) => {
      const pct = f.total_users > 0 ? Math.round((val / fBase) * 100) : 0;
      const fill = el("span", { style: `width:${pct}%` });
      return el(
        "div",
        { class: "admin-funnel-row" },
        el("div", { class: "admin-funnel-head" }, el("span", {}, label), el("b", {}, `${fmtInt(val)} (${pct}%)`)),
        el("div", { class: "bar" }, fill),
      );
    }),
  );

  // Surfaces & Check-ins + Vitals, Photos & Devices
  const fmtBreakdown = (items: Array<{ count: number } & Record<string, unknown>>, field: string) =>
    items.length ? items.map((x) => `${String(x[field])}: ${fmtInt(x.count)}`).join(" · ") : "None yet";

  const engagementCard = el(
    "section",
    { class: "admin-card" },
    el("h2", {}, "Training & check-in surfaces"),
    kvRow("Check-ins all-time", `${fmtInt(ov.checkins.users_30d)} users logged in 30d`, fmtInt(ov.checkins.total)),
    kvRow("By surface (30d)", fmtBreakdown(ov.checkins.by_source_30d, "source"), ""),
    kvRow("By kind (30d)", fmtBreakdown(ov.checkins.by_kind_30d, "kind"), ""),
    kvRow("By status (30d)", fmtBreakdown(ov.checkins.by_status_30d, "status"), ""),
    kvRow("Feedback (30d)", "Created / Addressed by agent", `${fmtInt(ov.feedback.created_30d)} / ${fmtInt(ov.feedback.addressed_30d)}`),
  );

  const devicesCard = el(
    "section",
    { class: "admin-card" },
    el("h2", {}, "Vitals, photos & hardware"),
    kvRow("Health vitals", `${fmtInt(ov.vitals.users_with_vitals)} users · ${fmtInt(ov.vitals.last_30d)} in 30d`, fmtInt(ov.vitals.total)),
    kvRow("Top vital metrics", fmtBreakdown(ov.vitals.top_metrics, "metric"), ""),
    kvRow("Progress photos", `${fmtInt(ov.photos.users_with_photos)} users · ${fmtInt(ov.photos.last_30d)} in 30d`, fmtInt(ov.photos.total)),
    kvRow("Even G2 glasses", `${fmtInt(ov.devices.users_with_glasses)} users · ${fmtInt(ov.devices.pairings_30d)} paired in 30d`, `${fmtInt(ov.devices.glasses_active_30d)} / ${fmtInt(ov.devices.glasses_total)}`),
    kvRow("Agent MCP tokens", `${fmtInt(ov.devices.users_with_agent_tokens)} users · active 30d / total`, `${fmtInt(ov.devices.agent_tokens_active_30d)} / ${fmtInt(ov.devices.agent_tokens_total)}`),
    kvRow("Admins", "CLI-managed rows in fitloop.admins", fmtInt(u.admins)),
  );

  // Recent billing events
  const billingContent = m.recent_billing_events.length
    ? el(
        "div",
        { class: "admin-table-wrap" },
        el(
          "table",
          { class: "admin-tbl" },
          el("thead", {}, el("tr", {}, el("th", {}, "Event"), el("th", {}, "User"), el("th", {}, "When"))),
          el(
            "tbody",
            {},
            ...m.recent_billing_events.map((ev) =>
              el("tr", {}, el("td", {}, el("code", {}, ev.type)), el("td", { class: "muted" }, ev.email ?? ev.user_id ?? "—"), el("td", {}, fmtRel(ev.received_at))),
            ),
          ),
        ),
      )
    : el("p", { class: "muted small" }, "No billing events recorded yet.");
  const billingCard = el("section", { class: "admin-card" }, el("h2", {}, "Recent billing events"), billingContent);

  // Users directory
  const tbody = el("tbody");
  const countSpan = el("span", { class: "admin-count" });

  function renderUserRows() {
    const rows = filteredUsers();
    countSpan.textContent = `Showing ${fmtInt(rows.length)} of ${fmtInt(state.users.length)}`;
    if (!rows.length) {
      tbody.replaceChildren(el("tr", {}, el("td", { colspan: "8", class: "muted small" }, "No matching users.")));
      return;
    }
    tbody.replaceChildren(
      ...rows.map((row) => {
        const planCell = el("td", { "data-label": "Plan" });
        planCell.append(planBadges(row.plan_tier, row.plan_source, row.is_admin));
        return el(
          "tr",
          { class: "clickable", onclick: () => void openUserModal(row.user_id) },
          el(
            "td",
            { class: "col-user", "data-label": "User" },
            el("strong", {}, row.email ?? row.user_id),
            el("div", { class: "muted tiny" }, `Joined ${fmtDate(row.first_seen_at)}${row.timezone ? ` · ${row.timezone}` : ""}`),
          ),
          planCell,
          el("td", { class: "num", "data-label": "Plans" }, fmtInt(row.plan_versions)),
          el("td", { class: "num", "data-label": "Check-ins 30d" }, fmtInt(row.checkins_30d)),
          el("td", { class: "num", "data-label": "Feedback open" }, fmtInt(row.feedback_open)),
          el("td", { class: "num", "data-label": "Vitals 30d" }, fmtInt(row.vitals_30d)),
          el("td", { class: "num", "data-label": "G2 / Tokens" }, `${fmtInt(row.glasses_paired)} / ${fmtInt(row.agent_tokens)}`),
          el("td", { "data-label": "Last active", style: "white-space:nowrap" }, fmtRel(row.last_active_at)),
        );
      }),
    );
  }

  const searchInput = el("input", {
    type: "search",
    placeholder: "Filter by email or user ID…",
    value: state.search,
  }) as HTMLInputElement;
  searchInput.addEventListener("input", () => {
    state.search = searchInput.value;
    renderUserRows();
  });

  const filterSelect = el(
    "select",
    { "aria-label": "Filter users" },
    el("option", { value: "all" }, "All users"),
    el("option", { value: "paying" }, "Paying only"),
    el("option", { value: "pro" }, "All Pro (incl. grants)"),
    el("option", { value: "free" }, "Free"),
    el("option", { value: "active7" }, "Active 7d"),
    el("option", { value: "with_plan" }, "Has plan"),
    el("option", { value: "with_glasses" }, "Has glasses"),
    el("option", { value: "admins" }, "Admins"),
  ) as HTMLSelectElement;
  filterSelect.value = state.filter;
  filterSelect.addEventListener("change", () => {
    state.filter = filterSelect.value;
    renderUserRows();
  });

  const sortCols: Array<[keyof AdminUserRow, string, boolean]> = [
    ["email", "User", false],
    ["plan_tier", "Plan", false],
    ["plan_versions", "Plans", true],
    ["checkins_30d", "Check-ins 30d", true],
    ["feedback_open", "Open FB", true],
    ["vitals_30d", "Vitals 30d", true],
    ["glasses_paired", "G2 / Tokens", true],
    ["last_active_at", "Last active", false],
  ];
  const thead = el(
    "thead",
    {},
    el(
      "tr",
      {},
      ...sortCols.map(([key, label, num]) =>
        el(
          "th",
          {
            class: `sortable${num ? " num" : ""}`,
            onclick: () => {
              if (state.sortKey === key) state.sortDir *= -1;
              else {
                state.sortKey = key;
                state.sortDir = key === "email" ? 1 : -1;
              }
              renderUserRows();
            },
          },
          label,
        ),
      ),
    ),
  );

  renderUserRows();

  const usersCard = el(
    "section",
    { class: "admin-card" },
    el("h2", {}, "Users", el("span", { class: "admin-tag" }, `${fmtInt(state.users.length)} total`)),
    el(
      "div",
      { class: "admin-toolbar" },
      searchInput,
      filterSelect,
      el("button", { class: "btn", type: "button", onclick: () => exportCsv(filteredUsers()) }, "Export CSV"),
      countSpan,
    ),
    el("div", { class: "admin-table-wrap" }, el("table", { class: "admin-tbl admin-users" }, thead, tbody)),
  );

  root.replaceChildren(
    head,
    kpi1,
    kpi2,
    chartCard,
    el("div", { class: "admin-two" }, monCard, funnelCard),
    el("div", { class: "admin-two" }, engagementCard, devicesCard),
    billingCard,
    usersCard,
  );
}

async function loadData() {
  root.replaceChildren(spinner());
  const [ovRes, uRes] = await Promise.all([
    adminFetch<AdminOverview & { error?: string }>(`/api/admin/overview?days=${state.days}`),
    adminFetch<{ users: AdminUserRow[]; error?: string }>("/api/admin/users?limit=500"),
  ]);
  if (ovRes.status === 401 || uRes.status === 401) {
    void boot();
    return;
  }
  if (ovRes.status === 403 || uRes.status === 403) {
    const s = await currentSession();
    root.replaceChildren(
      el(
        "div",
        { class: "panel signin" },
        el("h1", {}, "Admin access required"),
        el("p", { class: "muted" }, `Signed in as ${s?.user.email ?? "unknown account"}, which does not have FitLoop admin access.`),
        el("p", { class: "small" }, "Grant access from the CLI: ", el("code", {}, "projects/fitloop/scripts/make_admin.sh <email>")),
        el(
          "div",
          { class: "row", style: "margin-top:14px" },
          el("a", { class: "btn primary", href: "/today/" }, "Back to Today"),
          el(
            "button",
            {
              class: "btn",
              type: "button",
              onclick: async () => {
                await supabase.auth.signOut();
                location.reload();
              },
            },
            "Sign out",
          ),
        ),
      ),
    );
    return;
  }
  if (!ovRes.ok || !uRes.ok) {
    root.replaceChildren(
      el(
        "div",
        { class: "panel signin" },
        el("h1", {}, "Could not load dashboard"),
        el("p", { class: "error" }, ovRes.body.error ?? uRes.body.error ?? "Unexpected error"),
        el("button", { class: "btn primary", type: "button", onclick: () => void loadData() }, "Try again"),
      ),
    );
    return;
  }
  state.overview = ovRes.body;
  state.users = uRes.body.users ?? [];
  renderDashboard();
}

async function boot() {
  const s = await currentSession();
  if (!s) {
    root.replaceChildren(
      signInView({
        title: "Sign in for Admin",
        message: "Sign in with your FitLoop admin account to view business and usage metrics.",
        redirectTo: location.href,
        onSignedIn: () => void boot(),
      }),
    );
    return;
  }
  await loadData();
}

void boot();
