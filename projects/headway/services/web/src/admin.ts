// Headway Admin Dashboard (/admin/): riders, retention, Pro monetization (Stripe/App Store/Play),
// alerts & live tracking, surfaces (glasses/iOS/Android/MCP), corridors, and feed health.
// Accessible only to signed-in accounts listed in headway.admins (projects/headway/scripts/make_admin.sh).
import { api, el, requireSession, spinner } from "./supabase.ts";

const root = document.getElementById("app")!;

interface AdminOverview {
  generated_at: string;
  window_days: number;
  users: {
    total: number;
    dau: number;
    wau: number;
    mau: number;
    new_7d: number;
    new_prev_7d: number;
    new_30d: number;
    new_prev_30d: number;
    admins: number;
  };
  monetization: {
    paying_pro: number;
    stripe_annual: number;
    stripe_lifetime: number;
    app_store_annual: number;
    app_store_lifetime: number;
    play_annual: number;
    play_lifetime: number;
    active_grants: number;
    lapsed_paid: number;
    sandbox_active: number;
    billing_customers: number;
  };
  surfaces: {
    profiles_total: number;
    users_with_glasses: number;
    glasses_total: number;
    glasses_active_30d: number;
    users_with_push: number;
    push_ios_prod: number;
    push_ios_sandbox: number;
    push_android: number;
    users_with_tokens: number;
    tokens_total: number;
    tokens_active_30d: number;
    activity_tokens_total: number;
    users_with_live_activities: number;
  };
  engagement: {
    tracked_trips_now: number;
    notifications_window: number;
    notifications_24h: number;
    notifications_total: number;
    eta_shares_total: number;
    eta_shares_active: number;
    family_groups: number;
    family_members: number;
    family_invites_pending: number;
    agent_edit_enabled: number;
    agent_changes_total: number;
    agent_changes_undone: number;
    pairing_codes_used: number;
  };
  funnel: {
    total_users: number;
    configured_commute: number;
    enabled_push: number;
    paired_glasses_or_agent: number;
    paying_pro: number;
  };
  runtime: {
    realtime_configured: boolean;
    realtime_live: boolean;
    realtime_fetched_at: number | null;
    realtime_trips: number;
    realtime_alerts: number;
    realtime_error: string | null;
    timetable_version: string;
    timetable_valid_until: string;
    timetable_days_left: number;
    weather_cells: number;
    weather_cells_total: number;
    weather_alerts: number;
  };
  top_corridors: { pair: string; riders: number }[];
  daily_series: {
    date: string;
    active_users: number;
    new_users: number;
    notifications: number;
    eta_shares: number;
    agent_changes: number;
  }[];
  recent_billing_events: { id: string; type: string; user_id: string | null; email: string | null; received_at: string }[];
  pro_grants: { email: string; until: string | null; note: string | null; granted_at: string; active: boolean }[];
  derived: {
    dau_mau_pct: number | null;
    wau_mau_pct: number | null;
    paid_conversion_total_pct: number | null;
    paid_conversion_mau_pct: number | null;
    new_7d_delta_pct: number | null;
    new_30d_delta_pct: number | null;
    revenue_estimate: {
      annual_price_usd: number;
      lifetime_price_usd: number;
      est_arr_usd: number;
      est_lifetime_gross_usd: number;
    };
  };
}

interface AdminUser {
  user_id: string;
  email: string | null;
  provider: string;
  auth_created_at: string | null;
  last_sign_in_at: string | null;
  first_seen_at: string;
  last_active_at: string;
  is_admin: boolean;
  plan: {
    pro: boolean;
    source: "stripe" | "app_store" | "play" | "grant" | null;
    tier: "annual" | "lifetime" | null;
    environment: string | null;
    until: string | null;
    had_purchase: boolean;
    grant_note: string | null;
  };
  has_profile: boolean;
  commute_corridor: string | null;
  tracking_now: boolean;
  glasses_count: number;
  ios_devices: number;
  android_devices: number;
  tokens_count: number;
  live_activities_count: number;
  notifs_30d: number;
  notifs_total: number;
  eta_shares_count: number;
  in_family: boolean;
  agent_edit_enabled: boolean;
}

interface AdminUsersResponse {
  total: number;
  users: AdminUser[];
}

interface AdminUserDetail {
  user: {
    user_id: string;
    email: string | null;
    provider: string;
    created_at: string | null;
    last_sign_in_at: string | null;
    is_admin: boolean;
  };
  profile: {
    morning_from: string | null;
    morning_to: string | null;
    morning_usual: string | null;
    evening_from: string | null;
    evening_to: string | null;
    evening_usual: string | null;
    days: string[] | null;
    updated_at: string;
  } | null;
  tracked_trip: { trip_id: string; service_date: string; from_station: string; to_station: string; created_at: string } | null;
  family: { group_name: string; role: string; display_name: string; joined_at: string } | null;
  purchases: { id: string; source: string; product: string; tier: string; environment: string; expires_at: string | null; revoked_at: string | null; updated_at: string }[];
  grant: { email: string; until: string | null; note: string | null; granted_at: string } | null;
  glasses: { id: string; label: string; created_at: string; last_used_at: string | null }[];
  push_devices: { id: string; platform: string; environment: string; label: string; created_at: string; last_seen_at: string }[];
  tokens: { id: string; name: string; created_at: string; last_used_at: string | null }[];
  recent_notifications: { key: string; sent_at: string }[];
  agent_changes: { client: string | null; summary: string[]; created_at: string; undone_at: string | null }[];
}

type DailyMetric = "active_users" | "notifications" | "new_users" | "eta_shares" | "agent_changes";
type UserFilter = "all" | "paying" | "grant" | "free" | "active_7d" | "active_30d" | "glasses" | "family" | "admins";
type UserSort = "last_active_at" | "notifs_30d" | "first_seen_at" | "devices";

const state = {
  days: 30,
  dailyMetric: "active_users" as DailyMetric,
  search: "",
  filter: "all" as UserFilter,
  sort: "last_active_at" as UserSort,
  overview: null as AdminOverview | null,
  usersData: null as AdminUsersResponse | null,
};

const fmtNum = (n: number) => Math.round(n).toLocaleString();
const fmtCompact = (n: number) => (n >= 1_000_000 ? `${(n / 1_000_000).toFixed(1)}M` : n >= 10_000 ? `${(n / 1_000).toFixed(1)}k` : Math.round(n).toLocaleString());
const fmtUsd = (n: number) => new Intl.NumberFormat("en-US", { style: "currency", currency: "USD", maximumFractionDigits: n % 1 === 0 ? 0 : 2 }).format(n);
const fmtPct = (v: number | null) => (v === null ? "—" : `${v.toFixed(1)}%`);
const fmtDate = (iso: string | null | undefined) => (iso ? new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" }) : "—");
const fmtShortDay = (ymd: string) => {
  const [y, m, d] = ymd.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString(undefined, { month: "short", day: "numeric", timeZone: "UTC" });
};

function timeAgo(iso: string | number): string {
  const ms = typeof iso === "number" ? iso : Date.parse(iso);
  const s = Math.max(0, (Date.now() - ms) / 1000);
  if (s < 45) return "just now";
  if (s < 3600) return `${Math.round(s / 60)}m ago`;
  if (s < 86400) return `${Math.round(s / 3600)}h ago`;
  if (s < 86400 * 7) return `${Math.round(s / 86400)}d ago`;
  return new Date(ms).toLocaleDateString(undefined, { month: "short", day: "numeric" });
}

function tableWrap(table: HTMLElement): HTMLElement {
  return el("div", { class: "admin-table-wrap" }, table);
}

function svgEl<K extends keyof SVGElementTagNameMap>(tag: K, attrs: Record<string, string | number> = {}): SVGElementTagNameMap[K] {
  const node = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, String(v));
  return node;
}

function deltaPill(delta: number | null, suffix = ""): HTMLElement | null {
  if (delta === null) return null;
  const sign = delta > 0 ? "+" : "";
  const cls = delta > 0 ? "ok" : delta < 0 ? "bad" : "";
  return el("span", { class: `admin-pill ${cls}` }, `${sign}${delta.toFixed(1)}%${suffix}`);
}

function planLabel(u: AdminUser): { text: string; tone: string } {
  if (!u.plan.pro) return { text: u.plan.had_purchase ? "Free (lapsed)" : "Free", tone: u.plan.had_purchase ? "warn" : "" };
  const tier = u.plan.tier === "lifetime" ? "Lifetime" : "Annual";
  if (u.plan.source === "grant") return { text: "Pro · Grant", tone: "accent" };
  const src = u.plan.source === "app_store" ? "App Store" : u.plan.source === "play" ? "Google Play" : "Stripe";
  const envNote = u.plan.environment && u.plan.environment !== "production" ? " (sandbox)" : "";
  return { text: `Pro · ${src} ${tier}${envNote}`, tone: envNote ? "warn" : "ok" };
}

function copyText(text: string, btn?: HTMLElement) {
  navigator.clipboard?.writeText(text).then(() => {
    if (!btn) return;
    const old = btn.textContent;
    btn.textContent = "Copied!";
    setTimeout(() => (btn.textContent = old), 1400);
  }).catch(() => window.prompt("Copy:", text));
}

// ---------------------------------------------------------------- charts & sections

function buildDailyChart(ov: AdminOverview): HTMLElement {
  const labels: Record<DailyMetric, string> = {
    active_users: "Active riders",
    notifications: "Alerts sent",
    new_users: "New riders",
    eta_shares: "ETA shares",
    agent_changes: "Agent edits",
  };
  const series = ov.daily_series;
  const values = series.map((d) => d[state.dailyMetric]);
  const maxVal = Math.max(1, ...values);
  const totalVal = values.reduce((a, b) => a + b, 0);
  const peakIdx = values.reduce((best, v, i) => (v > values[best] ? i : best), 0);

  const readout = el(
    "span",
    { class: "muted small mono" },
    series.length
      ? state.dailyMetric === "active_users"
        ? `Peak: ${fmtNum(values[peakIdx])} on ${fmtShortDay(series[peakIdx].date)}`
        : `Total: ${fmtNum(totalVal)} in ${ov.window_days}d`
      : "No data"
  );

  const W = 560, H = 182, padL = 34, padR = 10, padT = 14, padB = 24;
  const innerW = W - padL - padR, innerH = H - padT - padB;
  const svg = svgEl("svg", { viewBox: `0 0 ${W} ${H}`, class: "admin-chart-svg", role: "img", "aria-label": `${labels[state.dailyMetric]} daily chart` });

  for (const frac of [0, 0.5, 1]) {
    const y = padT + innerH * (1 - frac);
    svg.append(svgEl("line", { x1: padL, x2: W - padR, y1: y, y2: y, class: "chart-grid" }));
    const label = svgEl("text", { x: padL - 6, y: y + 4, "text-anchor": "end", class: "chart-axis" });
    label.textContent = fmtCompact(Math.round(maxVal * frac));
    svg.append(label);
  }

  const step = innerW / Math.max(1, series.length);
  const barW = Math.max(2, Math.min(18, step * 0.68));
  series.forEach((pt, i) => {
    const v = pt[state.dailyMetric];
    const h = v > 0 ? Math.max(2, (v / maxVal) * innerH) : 0;
    const x = padL + i * step + (step - barW) / 2;
    const y = padT + innerH - h;
    const bar = svgEl("rect", { x, y, width: barW, height: h, rx: Math.min(3, barW / 2), class: "chart-bar accent" });
    const title = svgEl("title");
    title.textContent = `${fmtShortDay(pt.date)}: ${fmtNum(v)} ${labels[state.dailyMetric].toLowerCase()}`;
    bar.append(title);
    bar.addEventListener("mouseenter", () => (readout.textContent = `${fmtShortDay(pt.date)} · ${fmtNum(v)} ${labels[state.dailyMetric].toLowerCase()}`));
    svg.append(bar);
  });

  if (series.length) {
    for (const idx of [...new Set([0, Math.floor((series.length - 1) / 2), series.length - 1])]) {
      const tx = svgEl("text", { x: padL + idx * step + step / 2, y: H - 6, "text-anchor": idx === 0 ? "start" : idx === series.length - 1 ? "end" : "middle", class: "chart-axis" });
      tx.textContent = fmtShortDay(series[idx].date);
      svg.append(tx);
    }
  }

  const switcher = el(
    "div",
    { class: "admin-segmented", role: "radiogroup", "aria-label": "Daily chart metric" },
    ...(Object.keys(labels) as DailyMetric[]).map((key) =>
      el("button", { type: "button", role: "radio", "aria-checked": String(state.dailyMetric === key), onclick: () => { state.dailyMetric = key; paintDashboard(); } }, labels[key])
    )
  );

  return el("section", { class: "panel admin-card" }, el("div", { class: "admin-card-head" }, el("div", {}, el("h2", { style: "margin: 0" }, `Daily activity (${ov.window_days}d)`), readout), switcher), svg);
}

function buildKpiStrip(ov: AdminOverview): HTMLElement {
  const { users, monetization, surfaces, engagement, runtime, derived } = ov;
  const paidAnnual = monetization.stripe_annual + monetization.app_store_annual + monetization.play_annual;
  const paidLifetime = monetization.stripe_lifetime + monetization.app_store_lifetime + monetization.play_lifetime;
  const totalPush = surfaces.push_ios_prod + surfaces.push_ios_sandbox + surfaces.push_android;

  const kpi = (label: string, value: string, sub: (HTMLElement | string)[], badge?: HTMLElement | null) =>
    el(
      "div",
      { class: "panel admin-kpi" },
      el("div", { class: "row", style: "justify-content: space-between" }, el("span", { class: "admin-kpi-label" }, label), badge ?? null),
      el("div", { class: "admin-kpi-value mono" }, value),
      el("div", { class: "admin-kpi-sub muted small" }, ...sub)
    );

  const feedBadge = !runtime.realtime_configured
    ? el("span", { class: "admin-pill warn" }, "No 511 key")
    : runtime.realtime_error
      ? el("span", { class: "admin-pill bad" }, "Feed error")
      : runtime.realtime_live
        ? el("span", { class: "admin-pill ok" }, "Live")
        : el("span", { class: "admin-pill warn" }, "Stale");

  const ttTone = runtime.timetable_days_left <= 21 ? "bad" : runtime.timetable_days_left <= 45 ? "warn" : "ok";

  return el(
    "div",
    { class: "admin-kpi-grid" },
    kpi("Headway Riders", fmtNum(users.total), [`+${fmtNum(users.new_7d)} in 7d · +${fmtNum(users.new_30d)} in 30d`], deltaPill(derived.new_7d_delta_pct, " 7d")),
    kpi("Active Riders (MAU)", fmtNum(users.mau), [`DAU ${fmtNum(users.dau)} · WAU ${fmtNum(users.wau)} · DAU/MAU ${fmtPct(derived.dau_mau_pct)}`], derived.wau_mau_pct !== null ? el("span", { class: "admin-pill accent" }, `WAU/MAU ${fmtPct(derived.wau_mau_pct)}`) : null),
    kpi(
      "Paying Headway Pro",
      fmtNum(monetization.paying_pro),
      [
        `Est. ARR ${fmtUsd(derived.revenue_estimate.est_arr_usd)} (${paidAnnual} yr) · Lifetime ${fmtUsd(derived.revenue_estimate.est_lifetime_gross_usd)} (${paidLifetime})`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `${fmtPct(derived.paid_conversion_total_pct)} of riders · ${monetization.active_grants} comped · ${monetization.lapsed_paid} lapsed`),
      ],
      derived.paid_conversion_mau_pct !== null ? el("span", { class: "admin-pill ok" }, `${fmtPct(derived.paid_conversion_mau_pct)} of MAU`) : null
    ),
    kpi(
      `Alerts & Tracking (${ov.window_days}d)`,
      fmtCompact(engagement.notifications_window),
      [
        `${fmtNum(engagement.notifications_24h)} in 24h · ${fmtNum(engagement.tracked_trips_now)} tracking now`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `${fmtNum(engagement.eta_shares_active)} active ETA shares · ${fmtNum(surfaces.users_with_live_activities)} Live Activities`),
      ]
    ),
    kpi(
      "Connected Surfaces",
      fmtNum(surfaces.glasses_total + totalPush),
      [
        `${fmtNum(surfaces.glasses_total)} glasses (${fmtNum(surfaces.glasses_active_30d)} active 30d)`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `${fmtNum(surfaces.push_ios_prod + surfaces.push_ios_sandbox)} iOS · ${fmtNum(surfaces.push_android)} Android · ${fmtNum(surfaces.tokens_total)} MCP tokens`),
      ]
    ),
    kpi(
      "Feed & Timetable",
      `${runtime.timetable_days_left}d left`,
      [
        `Caltrain 511: ${runtime.realtime_trips} trips · ${runtime.realtime_alerts} alerts${runtime.realtime_fetched_at ? ` (${timeAgo(runtime.realtime_fetched_at)})` : ""}`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `NWS weather ${runtime.weather_cells}/${runtime.weather_cells_total} cells · valid until ${runtime.timetable_valid_until}`),
      ],
      el("span", { class: "row tight" }, feedBadge, el("span", { class: `admin-pill ${ttTone}` }, `${runtime.timetable_days_left}d`))
    )
  );
}

function buildFunnelAndMonetization(ov: AdminOverview): HTMLElement {
  const { funnel, monetization, derived } = ov;
  const base = Math.max(1, funnel.total_users);
  const steps = [
    { label: "Total Headway riders", count: funnel.total_users },
    { label: "Configured commute profile", count: funnel.configured_commute },
    { label: "Enabled push alerts (iOS/Android)", count: funnel.enabled_push },
    { label: "Paired Even G2 glasses or MCP", count: funnel.paired_glasses_or_agent },
    { label: "Paying Headway Pro", count: funnel.paying_pro },
  ];

  const funnelPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Activation & conversion funnel"),
    el("p", { class: "muted small", style: "margin-bottom: 14px" }, "Share of Headway riders reaching each product milestone."),
    el(
      "div",
      { class: "stack", style: "gap: 12px" },
      ...steps.map((s) => {
        const share = funnel.total_users > 0 ? (s.count / base) * 100 : 0;
        return el(
          "div",
          {},
          el("div", { class: "row", style: "justify-content: space-between; margin-bottom: 4px" }, el("span", { class: "small" }, s.label), el("span", { class: "small mono" }, `${fmtNum(s.count)} (${share.toFixed(1)}%)`)),
          el("div", { class: "admin-meter" }, el("div", { class: "admin-meter-fill", style: `width: ${Math.min(100, share)}%` }))
        );
      })
    )
  );

  const monRows: [string, string, string][] = [
    ["Stripe · Annual", fmtNum(monetization.stripe_annual), `${fmtUsd(monetization.stripe_annual * derived.revenue_estimate.annual_price_usd)}/yr est.`],
    ["Stripe · Lifetime", fmtNum(monetization.stripe_lifetime), `${fmtUsd(monetization.stripe_lifetime * derived.revenue_estimate.lifetime_price_usd)} gross est.`],
    ["App Store · Annual", fmtNum(monetization.app_store_annual), `${fmtUsd(monetization.app_store_annual * derived.revenue_estimate.annual_price_usd)}/yr est.`],
    ["App Store · Lifetime", fmtNum(monetization.app_store_lifetime), `${fmtUsd(monetization.app_store_lifetime * derived.revenue_estimate.lifetime_price_usd)} gross est.`],
    ["Google Play · Annual", fmtNum(monetization.play_annual), `${fmtUsd(monetization.play_annual * derived.revenue_estimate.annual_price_usd)}/yr est.`],
    ["Google Play · Lifetime", fmtNum(monetization.play_lifetime), `${fmtUsd(monetization.play_lifetime * derived.revenue_estimate.lifetime_price_usd)} gross est.`],
    ["Pro Grants (comped)", fmtNum(monetization.active_grants), "Active rows in headway.pro_grants"],
    ["Lapsed Paid", fmtNum(monetization.lapsed_paid), "Former production buyers no longer active"],
    ["Sandbox Active", fmtNum(monetization.sandbox_active), "Test purchases (excluded from paying Pro)"],
    ["Stripe Customers", fmtNum(monetization.billing_customers), "Accounts that opened Stripe checkout/portal"],
  ];

  const monPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Monetization & plan mix"),
    tableWrap(
      el(
        "table",
        { class: "admin-table compact" },
        el("thead", {}, el("tr", {}, el("th", {}, "Segment"), el("th", { class: "num" }, "Count"), el("th", {}, "Notes"))),
        el("tbody", {}, ...monRows.map(([n, c, note]) => el("tr", {}, el("td", {}, n), el("td", { class: "num mono" }, c), el("td", { class: "muted small" }, note))))
      )
    ),
    el("p", { class: "tiny muted", style: "margin: 10px 0 0" }, `Estimates multiply active production rows by US list prices ($${derived.revenue_estimate.annual_price_usd}/yr, $${derived.revenue_estimate.lifetime_price_usd} lifetime).`)
  );

  return el("div", { class: "admin-grid-2" }, funnelPanel, monPanel);
}

function buildCorridorsAndFeatures(ov: AdminOverview): HTMLElement {
  const { top_corridors, surfaces, engagement } = ov;
  const corridorPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Top commute corridors"),
    top_corridors.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact" },
            el("thead", {}, el("tr", {}, el("th", {}, "Morning corridor"), el("th", { class: "num" }, "Riders"))),
            el("tbody", {}, ...top_corridors.map((c) => el("tr", {}, el("td", { class: "mono small" }, c.pair), el("td", { class: "num mono" }, fmtNum(c.riders)))))
          )
        )
      : el("p", { class: "muted small" }, "No configured commute corridors yet.")
  );

  const featureRows: [string, string, string][] = [
    ["Commute Profiles", fmtNum(surfaces.profiles_total), "Saved morning/evening legs and alert preferences"],
    ["Even G2 Glasses", fmtNum(surfaces.glasses_total), `${fmtNum(surfaces.glasses_active_30d)} active in 30d across ${fmtNum(surfaces.users_with_glasses)} riders (${fmtNum(engagement.pairing_codes_used)} pairings)`],
    ["Push Phones", fmtNum(surfaces.push_ios_prod + surfaces.push_ios_sandbox + surfaces.push_android), `${fmtNum(surfaces.push_ios_prod)} iOS prod · ${fmtNum(surfaces.push_ios_sandbox)} iOS sandbox · ${fmtNum(surfaces.push_android)} Android (${fmtNum(surfaces.users_with_push)} riders)`],
    ["Live Activities", fmtNum(surfaces.activity_tokens_total), `${fmtNum(surfaces.users_with_live_activities)} iPhone riders with ActivityKit tokens`],
    ["Family Groups", fmtNum(engagement.family_groups), `${fmtNum(engagement.family_members)} members · ${fmtNum(engagement.family_invites_pending)} pending invites`],
    ["Live ETA Shares", fmtNum(engagement.eta_shares_total), `${fmtNum(engagement.eta_shares_active)} active right now`],
    ["Assistants (MCP)", fmtNum(surfaces.tokens_total), `${fmtNum(surfaces.tokens_active_30d)} active in 30d · ${fmtNum(engagement.agent_edit_enabled)} allow commute edits · ${fmtNum(engagement.agent_changes_total)} edits (${fmtNum(engagement.agent_changes_undone)} undone)`],
  ];

  const featurePanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Platform & feature adoption"),
    el(
      "div",
      { class: "admin-stat-list" },
      ...featureRows.map(([label, val, detail]) =>
        el("div", { class: "admin-stat-row" }, el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, label), el("span", { class: "mono small" }, val)), el("div", { class: "tiny muted" }, detail))
      )
    )
  );

  return el("div", { class: "admin-grid-2" }, corridorPanel, featurePanel);
}

// ---------------------------------------------------------------- user directory & detail

function filterAndSortUsers(users: AdminUser[]): AdminUser[] {
  const q = state.search.trim().toLowerCase();
  const now = Date.now();
  return users
    .filter((u) => {
      if (q && !`${u.email ?? ""} ${u.user_id} ${u.commute_corridor ?? ""} ${u.provider}`.toLowerCase().includes(q)) return false;
      switch (state.filter) {
        case "paying": return u.plan.pro && u.plan.source !== "grant" && u.plan.environment === "production";
        case "grant": return u.plan.pro && u.plan.source === "grant";
        case "free": return !u.plan.pro;
        case "active_7d": return now - Date.parse(u.last_active_at) <= 7 * 86400_000;
        case "active_30d": return now - Date.parse(u.last_active_at) <= 30 * 86400_000;
        case "glasses": return u.glasses_count > 0;
        case "family": return u.in_family;
        case "admins": return u.is_admin;
        default: return true;
      }
    })
    .sort((a, b) => {
      switch (state.sort) {
        case "notifs_30d": return b.notifs_30d - a.notifs_30d || Date.parse(b.last_active_at) - Date.parse(a.last_active_at);
        case "first_seen_at": return Date.parse(b.first_seen_at) - Date.parse(a.first_seen_at);
        case "devices": return (b.glasses_count + b.ios_devices + b.android_devices) - (a.glasses_count + a.ios_devices + a.android_devices);
        case "last_active_at":
        default: return Date.parse(b.last_active_at) - Date.parse(a.last_active_at);
      }
    });
}

function exportUsersCsv(users: AdminUser[]) {
  const cols = ["user_id", "email", "provider", "is_admin", "plan_pro", "plan_source", "plan_tier", "plan_until", "first_seen_at", "last_active_at", "commute_corridor", "glasses_count", "ios_devices", "android_devices", "tokens_count", "notifs_30d", "notifs_total", "eta_shares_count", "in_family"];
  const esc = (v: unknown) => { const s = v == null ? "" : String(v); return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; };
  const lines = [cols.join(","), ...users.map((u) => [u.user_id, u.email ?? "", u.provider, u.is_admin, u.plan.pro, u.plan.source ?? "", u.plan.tier ?? "", u.plan.until ?? "", u.first_seen_at, u.last_active_at, u.commute_corridor ?? "", u.glasses_count, u.ios_devices, u.android_devices, u.tokens_count, u.notifs_30d, u.notifs_total, u.eta_shares_count, u.in_family].map(esc).join(","))];
  const url = URL.createObjectURL(new Blob([lines.join("\n") + "\n"], { type: "text/csv;charset=utf-8" }));
  const a = el("a", { href: url, download: `headway-users-${new Date().toISOString().slice(0, 10)}.csv` });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 4000);
}

async function openUserDetail(u: AdminUser) {
  const dlg = el("dialog", { class: "admin-dialog" });
  const close = () => { dlg.close(); dlg.remove(); };
  const body = el("div", { class: "dialog-body" }, spinner());
  const copyIdBtn = el("button", { class: "btn sm", type: "button", onclick: () => copyText(u.user_id, copyIdBtn) }, "Copy user ID");
  const copyProBtn = u.email ? el("button", { class: "btn sm", type: "button", onclick: () => copyText(`scripts/grant_pro.sh headway ${u.email}`, copyProBtn!) }, "Copy Pro grant CLI") : null;
  const foot = el("div", { class: "dialog-foot" }, copyIdBtn, copyProBtn, el("button", { class: "btn primary sm", type: "button", onclick: close }, "Close"));
  dlg.append(body, foot);
  dlg.addEventListener("cancel", () => dlg.remove());
  dlg.addEventListener("click", (ev) => { if (ev.target === dlg) close(); });
  document.body.append(dlg);
  dlg.showModal();

  const res = await api<AdminUserDetail & { error?: string }>(`/api/admin/users/${encodeURIComponent(u.user_id)}`);
  if (!res.ok) {
    body.replaceChildren(el("p", { class: "error" }, res.body?.error ?? "Failed to load user details."));
    return;
  }
  const d = res.body;
  const plan = planLabel(u);
  body.replaceChildren(
    el(
      "div",
      {},
      el(
        "div",
        { class: "row", style: "justify-content: space-between; align-items: start; margin-bottom: 12px" },
        el("div", {}, el("h2", { style: "margin: 0 0 4px" }, d.user.email ?? "(no email)"), el("div", { class: "tiny mono muted" }, d.user.user_id), el("div", { class: "tiny muted", style: "margin-top: 4px" }, `${d.user.provider} · HEJI joined ${fmtDate(d.user.created_at)} · Headway first seen ${fmtDate(u.first_seen_at)} · Last active ${timeAgo(u.last_active_at)}`)),
        el("div", { class: "row tight" }, el("span", { class: `admin-pill ${plan.tone}` }, plan.text), d.user.is_admin ? el("span", { class: "admin-pill warn" }, "Admin") : null)
      ),
      el(
        "div",
        { class: "admin-detail-stats" },
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Morning commute"), el("div", { class: "mono small" }, d.profile?.morning_from ? `${d.profile.morning_from} -> ${d.profile.morning_to}` : "Not set"), el("div", { class: "tiny muted" }, d.profile?.morning_usual ? `Usual ${d.profile.morning_usual}` : "")),
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Evening commute"), el("div", { class: "mono small" }, d.profile?.evening_from ? `${d.profile.evening_from} -> ${d.profile.evening_to}` : "Not set"), el("div", { class: "tiny muted" }, d.profile?.evening_usual ? `Usual ${d.profile.evening_usual}` : "")),
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Alerts (30d)"), el("div", { class: "mono small" }, `${fmtNum(u.notifs_30d)} (${fmtNum(u.notifs_total)} total)`), el("div", { class: "tiny muted" }, `${u.live_activities_count} Live Activity tokens`)),
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Family"), el("div", { class: "small" }, d.family ? `${d.family.group_name} (${d.family.role})` : "None"), el("div", { class: "tiny muted" }, d.tracked_trip ? `Tracking #${d.tracked_trip.trip_id}` : "No active trip"))
      ),
      d.purchases.length || d.grant
        ? el(
            "div",
            { style: "margin-top: 14px" },
            el("h3", {}, "Billing & grants"),
            d.grant ? el("p", { class: "small" }, el("span", { class: "admin-pill accent" }, "Pro grant"), ` ${d.grant.until ? `until ${fmtDate(d.grant.until)}` : "for good"}${d.grant.note ? ` · ${d.grant.note}` : ""}`) : null,
            d.purchases.length
              ? tableWrap(
                  el(
                    "table",
                    { class: "admin-table compact" },
                    el("thead", {}, el("tr", {}, el("th", {}, "Source"), el("th", {}, "Tier"), el("th", {}, "Env"), el("th", {}, "Expires"), el("th", {}, "Revoked"))),
                    el("tbody", {}, ...d.purchases.map((p) => el("tr", {}, el("td", {}, p.source), el("td", {}, p.tier), el("td", {}, p.environment), el("td", { class: "small mono" }, p.expires_at ? fmtDate(p.expires_at) : "Lifetime"), el("td", { class: "small" }, p.revoked_at ? fmtDate(p.revoked_at) : "—"))))
                  )
                )
              : null
          )
        : null,
      el(
        "div",
        { class: "admin-grid-2", style: "margin-top: 14px" },
        el(
          "div",
          {},
          el("h3", {}, `Devices (${d.glasses.length} glasses · ${d.push_devices.length} phones)`),
          ...d.glasses.map((g) => el("div", { class: "small muted" }, `Glasses "${g.label}" · ${g.last_used_at ? `used ${timeAgo(g.last_used_at)}` : "never used"}`)),
          ...d.push_devices.map((p) => el("div", { class: "small muted" }, `${p.platform.toUpperCase()} "${p.label}" (${p.environment}) · seen ${timeAgo(p.last_seen_at)}`)),
          !d.glasses.length && !d.push_devices.length ? el("p", { class: "small muted" }, "No paired devices.") : null
        ),
        el(
          "div",
          {},
          el("h3", {}, `Assistants (${d.tokens.length} tokens · ${d.agent_changes.length} edits)`),
          ...d.tokens.map((t) => el("div", { class: "small muted" }, `Token "${t.name}" · ${t.last_used_at ? `used ${timeAgo(t.last_used_at)}` : "never used"}`)),
          ...d.agent_changes.slice(0, 5).map((c) => el("div", { class: "tiny muted" }, `${c.client ?? "Assistant"}: ${c.summary.join("; ")}${c.undone_at ? " (undone)" : ""} · ${timeAgo(c.created_at)}`)),
          !d.tokens.length && !d.agent_changes.length ? el("p", { class: "small muted" }, "No assistant tokens or edits.") : null
        )
      )
    )
  );
}

function buildUsersSection(usersData: AdminUsersResponse): HTMLElement {
  const filters: { id: UserFilter; label: string }[] = [
    { id: "all", label: `All (${usersData.users.length})` },
    { id: "paying", label: "Paying Pro" },
    { id: "grant", label: "Pro Grant" },
    { id: "free", label: "Free" },
    { id: "active_7d", label: "Active 7d" },
    { id: "active_30d", label: "Active 30d" },
    { id: "glasses", label: "Glasses" },
    { id: "family", label: "Family" },
    { id: "admins", label: "Admins" },
  ];

  const searchInput = el("input", { type: "search", placeholder: "Search email, ID, or corridor…", value: state.search, class: "admin-search" });
  const sortSelect = el(
    "select",
    { class: "admin-sort", "aria-label": "Sort riders" },
    el("option", { value: "last_active_at" }, "Sort: Last active"),
    el("option", { value: "notifs_30d" }, "Sort: Alerts (30d)"),
    el("option", { value: "devices" }, "Sort: Devices"),
    el("option", { value: "first_seen_at" }, "Sort: Joined Headway")
  ) as HTMLSelectElement;
  sortSelect.value = state.sort;

  const countNote = el("span", { class: "muted small" });
  const tableHost = el("div", { class: "admin-table-wrap" });

  searchInput.addEventListener("input", () => { state.search = searchInput.value; paintUsersTable(usersData, tableHost, countNote); });
  sortSelect.addEventListener("change", () => { state.sort = sortSelect.value as UserSort; paintUsersTable(usersData, tableHost, countNote); });
  paintUsersTable(usersData, tableHost, countNote);

  return el(
    "section",
    { class: "panel admin-card" },
    el(
      "div",
      { class: "admin-card-head" },
      el("div", {}, el("h2", { style: "margin: 0" }, "Riders & usage"), countNote),
      el(
        "div",
        { class: "admin-users-controls" },
        searchInput,
        el("div", { class: "row tight admin-users-subcontrols" }, sortSelect, el("button", { class: "btn sm", type: "button", onclick: () => exportUsersCsv(filterAndSortUsers(usersData.users)) }, "Export CSV"))
      )
    ),
    el(
      "div",
      { class: "admin-chips" },
      ...filters.map((f) => el("button", { type: "button", class: "admin-chip", "aria-pressed": String(state.filter === f.id), onclick: () => { state.filter = f.id; paintDashboard(); } }, f.label))
    ),
    tableHost,
    el("p", { class: "tiny muted", style: "margin: 10px 0 0" }, "Tap any rider to view their commute config, billing, devices, and alerts.")
  );
}

function paintUsersTable(usersData: AdminUsersResponse, host: HTMLElement, countNote: HTMLElement) {
  const rows = filterAndSortUsers(usersData.users);
  countNote.textContent = `Showing ${fmtNum(rows.length)} of ${fmtNum(usersData.total)} Headway riders`;
  if (!rows.length) {
    host.replaceChildren(el("p", { class: "muted small", style: "padding: 20px 0; text-align: center" }, "No riders match the current filter."));
    return;
  }
  host.replaceChildren(
    el(
      "table",
      { class: "admin-table admin-users-table" },
      el("thead", {}, el("tr", {}, el("th", {}, "Rider"), el("th", {}, "Plan"), el("th", {}, "Commute"), el("th", { class: "num" }, "Devices"), el("th", { class: "num" }, "Alerts (30d)"), el("th", {}, "Activity"))),
      el(
        "tbody",
        {},
        ...rows.map((u) => {
          const plan = planLabel(u);
          return el(
            "tr",
            { class: "clickable-row", onclick: () => void openUserDetail(u) },
            el(
              "td",
              { class: "user-primary-cell" },
              el("div", { class: "row tight" }, el("strong", { class: "small user-email" }, u.email ?? "(no email)"), u.is_admin ? el("span", { class: "admin-pill warn" }, "Admin") : null, u.tracking_now ? el("span", { class: "admin-pill ok" }, "Tracking") : null),
              el("div", { class: "tiny muted" }, `${u.provider} · joined ${fmtDate(u.first_seen_at)}${u.in_family ? " · family" : ""}`)
            ),
            el("td", { "data-label": "Plan" }, el("span", { class: `admin-pill ${plan.tone}` }, plan.text), u.plan.until ? el("div", { class: "tiny muted" }, `until ${fmtDate(u.plan.until)}`) : null),
            el("td", { "data-label": "Commute", class: "mono small" }, u.commute_corridor ?? (u.has_profile ? "Custom" : "—")),
            el("td", { "data-label": "Devices", class: "num mono tiny muted" }, el("div", {}, `${u.glasses_count} G2 · ${u.ios_devices} iOS · ${u.android_devices} And`), el("div", {}, `${u.tokens_count} MCP · ${u.live_activities_count} LA`)),
            el("td", { "data-label": "Alerts (30d)", class: "num mono small" }, el("div", {}, fmtNum(u.notifs_30d)), el("div", { class: "tiny muted" }, `${fmtNum(u.notifs_total)} total · ${u.eta_shares_count} ETA`)),
            el("td", { "data-label": "Last active", class: "small" }, timeAgo(u.last_active_at))
          );
        })
      )
    )
  );
}

function buildOpsWatch(ov: AdminOverview): HTMLElement {
  const { runtime, recent_billing_events, pro_grants } = ov;
  const feedPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Realtime feed & timetable status"),
    el(
      "div",
      { class: "admin-stat-list" },
      el("div", { class: "admin-stat-row" }, el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, "511.org Realtime"), el("span", { class: `admin-pill ${runtime.realtime_error ? "bad" : runtime.realtime_live ? "ok" : "warn"}` }, runtime.realtime_error ? "Error" : runtime.realtime_live ? "Live" : "Stale")), el("div", { class: "tiny muted" }, runtime.realtime_error ?? `${runtime.realtime_trips} live trips · ${runtime.realtime_alerts} service alerts${runtime.realtime_fetched_at ? ` · fetched ${timeAgo(runtime.realtime_fetched_at)}` : ""}`)),
      el("div", { class: "admin-stat-row" }, el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, "Compiled Timetable"), el("span", { class: "mono small" }, `${runtime.timetable_days_left} days left`)), el("div", { class: "tiny muted" }, `Version ${runtime.timetable_version} · valid until ${runtime.timetable_valid_until}`)),
      el("div", { class: "admin-stat-row" }, el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, "NWS Station Weather"), el("span", { class: "mono small" }, `${runtime.weather_cells}/${runtime.weather_cells_total} cells`)), el("div", { class: "tiny muted" }, `${runtime.weather_alerts} active weather alerts`))
    )
  );

  const billingPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Billing events & Pro grants"),
    el("h3", {}, `Recent billing events (${recent_billing_events.length})`),
    recent_billing_events.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact", style: "margin-bottom: 14px" },
            el("thead", {}, el("tr", {}, el("th", {}, "Event"), el("th", {}, "Account"), el("th", {}, "When"))),
            el("tbody", {}, ...recent_billing_events.slice(0, 10).map((e) => el("tr", {}, el("td", { class: "tiny mono" }, e.type), el("td", { class: "small muted" }, e.email ?? (e.user_id ? e.user_id.slice(0, 8) : "—")), el("td", { class: "tiny muted" }, timeAgo(e.received_at)))))
          )
        )
      : el("p", { class: "muted small", style: "margin-bottom: 14px" }, "No billing events recorded yet."),
    el("h3", {}, `Pro grants (${pro_grants.length})`),
    pro_grants.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact", style: "margin-bottom: 12px" },
            el("thead", {}, el("tr", {}, el("th", {}, "Email"), el("th", {}, "Status"), el("th", {}, "Note"))),
            el("tbody", {}, ...pro_grants.map((g) => el("tr", {}, el("td", { class: "small mono" }, g.email), el("td", {}, el("span", { class: `admin-pill ${g.active ? "ok" : ""}` }, g.active ? (g.until ? `until ${fmtDate(g.until)}` : "for good") : "expired")), el("td", { class: "small muted" }, g.note ?? "—"))))
          )
        )
      : el("p", { class: "muted small", style: "margin-bottom: 12px" }, "No Pro grants."),
    el("div", { class: "tiny muted admin-cli-note" }, "CLI: ", el("code", {}, "projects/headway/scripts/make_admin.sh <email>"), " · ", el("code", {}, "scripts/grant_pro.sh headway <email>"))
  );

  return el("div", { class: "admin-grid-2" }, feedPanel, billingPanel);
}

// ---------------------------------------------------------------- render & load

function paintDashboard() {
  const ov = state.overview, usersData = state.usersData;
  if (!ov || !usersData) return;

  const windowControl = el(
    "div",
    { class: "admin-segmented", role: "radiogroup", "aria-label": "Analytics window" },
    ...[7, 30, 90].map((d) => el("button", { type: "button", role: "radio", "aria-checked": String(state.days === d), onclick: () => { if (state.days !== d) { state.days = d; void load(); } } }, `${d}d`))
  );

  root.replaceChildren(
    el(
      "div",
      { class: "admin-page" },
      el(
        "div",
        { class: "admin-page-head" },
        el("div", {}, el("h1", { style: "margin: 0" }, "Headway Admin"), el("p", { class: "muted small", style: "margin: 4px 0 0" }, `Product & business metrics · updated ${timeAgo(ov.generated_at)} · ${ov.users.admins} ${ov.users.admins === 1 ? "admin" : "admins"}`)),
        el("div", { class: "row tight" }, windowControl, el("button", { class: "btn sm", type: "button", onclick: () => void load() }, "Refresh"))
      ),
      buildKpiStrip(ov),
      buildDailyChart(ov),
      buildFunnelAndMonetization(ov),
      buildCorridorsAndFeatures(ov),
      buildUsersSection(usersData),
      buildOpsWatch(ov)
    )
  );
}

function showForbidden() {
  root.replaceChildren(
    el(
      "div",
      { class: "panel signin" },
      el("h1", {}, "Admin access required"),
      el("p", { class: "muted" }, "This dashboard is restricted to Headway admins. Admin access is granted manually through the repository CLI."),
      el("div", { class: "row", style: "margin-top: 16px" }, el("a", { class: "btn primary", href: "/" }, "Back to Trains"))
    )
  );
}

async function load() {
  root.replaceChildren(spinner());
  const s = await requireSession(root, () => void load());
  if (!s) return;
  const [ovRes, usersRes] = await Promise.all([
    api<AdminOverview & { error?: string }>(`/api/admin/overview?days=${state.days}`),
    api<AdminUsersResponse & { error?: string }>("/api/admin/users?limit=500"),
  ]);
  if (ovRes.status === 403 || usersRes.status === 403) {
    showForbidden();
    return;
  }
  if (ovRes.status === 401 || usersRes.status === 401) {
    await requireSession(root, () => void load());
    return;
  }
  if (!ovRes.ok || !usersRes.ok) {
    root.replaceChildren(
      el("div", { class: "panel" }, el("h2", {}, "Could not load admin dashboard"), el("p", { class: "error" }, ovRes.body?.error ?? usersRes.body?.error ?? "Request failed"), el("button", { class: "btn sm", type: "button", style: "margin-top: 10px", onclick: () => void load() }, "Retry"))
    );
    return;
  }
  state.overview = ovRes.body;
  state.usersData = usersRes.body;
  paintDashboard();
}

void load();
