// G2 Digest Admin Dashboard (/admin/): readers, retention, Pro monetization (Stripe/App Store/Play),
// editions & build pipeline health, audio storage, engagement signals, and surfaces.
// Accessible only to signed-in accounts listed in g2digest.admins (projects/g2digest/scripts/make_admin.sh).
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
  content: {
    editions_total: number;
    editions_window: number;
    editions_published: number;
    editions_draft: number;
    editions_scheduled: number;
    cards_total: number;
    audio_sec_total: number;
    briefs_total: number;
    bookmarks_total: number;
    shares_total: number;
    shares_active: number;
    signals_total: number;
    signals_window: number;
  };
  pipeline: {
    runs_total: number;
    runs_window: number;
    runs_ok: number;
    runs_error: number;
    runs_window_ok: number;
    runs_window_error: number;
    publish_runs: number;
    validate_runs: number;
  };
  storage: {
    audio_bytes: number;
    audio_files: number;
    users_with_audio: number;
  };
  surfaces: {
    users_with_glasses: number;
    glasses_total: number;
    glasses_active_30d: number;
    feeds_total: number;
    feeds_active_30d: number;
    users_with_tokens: number;
    tokens_total: number;
    tokens_active_30d: number;
    push_ios_prod: number;
    push_ios_sandbox: number;
    push_android: number;
  };
  funnel: {
    total_users: number;
    configured_brief: number;
    published_edition: number;
    paired_surface: number;
    paying_pro: number;
  };
  daily_series: {
    date: string;
    active_users: number;
    new_users: number;
    editions: number;
    build_runs: number;
    signals: number;
  }[];
  build_agents: { agent: string; runs_window: number; ok_total: number; error_total: number; unique_users: number }[];
  signal_mix: { signal: string; count_window: number; count_total: number }[];
  languages: { language: string; users: number }[];
  guide_versions: { guide_version: string; editions: number }[];
  failed_builds: {
    id: string;
    user_id: string;
    email: string | null;
    action: string;
    edition_date: string | null;
    error_count: number;
    agent_name: string | null;
    first_error: unknown;
    created_at: string;
  }[];
  top_storage: { user_id: string; email: string | null; audio_files: number; audio_bytes: number; editions_count: number }[];
  recent_billing_events: { id: string; type: string; user_id: string | null; email: string | null; received_at: string }[];
  pro_grants: { email: string; until: string | null; note: string | null; granted_at: string; active: boolean }[];
  derived: {
    dau_mau_pct: number | null;
    wau_mau_pct: number | null;
    paid_conversion_total_pct: number | null;
    paid_conversion_mau_pct: number | null;
    new_7d_delta_pct: number | null;
    new_30d_delta_pct: number | null;
    build_success_rate_pct: number | null;
    build_window_success_rate_pct: number | null;
    avg_cards_per_edition: number;
    avg_audio_sec_per_edition: number;
    avg_storage_per_user_bytes: number;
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
  language: string;
  brief_version: number | null;
  editions_total: number;
  editions_30d: number;
  cards_total: number;
  audio_sec_total: number;
  last_edition_at: string | null;
  audio_bytes: number;
  audio_files: number;
  builds_30d: number;
  build_errors_30d: number;
  signals_30d: number;
  bookmarks_count: number;
  glasses_count: number;
  feeds_count: number;
  tokens_count: number;
  ios_devices: number;
  android_devices: number;
}

interface AdminUsersResponse {
  total: number;
  users: AdminUser[];
}

interface AdminUserDetail {
  user: { user_id: string; email: string | null; provider: string; created_at: string | null; last_sign_in_at: string | null; is_admin: boolean };
  profile: { language: string; delivery: { time?: string; timezone?: string; days?: string[] } | null; updated_at: string } | null;
  brief: { brief_version: number; section_count: number; updated_at: string } | null;
  purchases: { id: string; source: string; product: string; tier: string; environment: string; expires_at: string | null; revoked_at: string | null; updated_at: string }[];
  grant: { email: string; until: string | null; note: string | null; granted_at: string } | null;
  editions: { date: string; title: string; status: string; total_cards: number; total_audio_sec: number; guide_version: string; brief_version: number; published_at: string }[];
  build_runs: { action: string; edition_date: string | null; status: string; error_count: number; warning_count: number; agent_name: string | null; created_at: string }[];
  devices: { id: string; kind: string; label: string; created_at: string; last_used_at: string | null }[];
  tokens: { id: string; name: string; created_at: string; last_used_at: string | null }[];
  push_devices: { ios: number; android: number };
  shares_active: number;
}

type DailyMetric = "active_users" | "editions" | "build_runs" | "signals" | "new_users";
type UserFilter = "all" | "paying" | "grant" | "free" | "active_7d" | "active_30d" | "publishers" | "glasses" | "admins";
type UserSort = "editions_total" | "audio_bytes" | "last_active_at" | "builds_30d" | "first_seen_at";

const state = {
  days: 30,
  dailyMetric: "active_users" as DailyMetric,
  search: "",
  filter: "all" as UserFilter,
  sort: "editions_total" as UserSort,
  overview: null as AdminOverview | null,
  usersData: null as AdminUsersResponse | null,
};

const fmtNum = (n: number) => Math.round(n).toLocaleString();
const fmtCompact = (n: number) => (n >= 1_000_000 ? `${(n / 1_000_000).toFixed(1)}M` : n >= 10_000 ? `${(n / 1_000).toFixed(1)}k` : Math.round(n).toLocaleString());
const fmtUsd = (n: number) => new Intl.NumberFormat("en-US", { style: "currency", currency: "USD", maximumFractionDigits: n % 1 === 0 ? 0 : 2 }).format(n);
const fmtPct = (v: number | null) => (v === null ? "—" : `${v.toFixed(1)}%`);
const fmtDate = (iso: string | null | undefined) => (iso ? new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" }) : "—");

function fmtBytes(n: number): string {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(n < 10 * 1024 ? 1 : 0)} KB`;
  if (n < 1024 * 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(n < 10 * 1024 * 1024 ? 1 : 0)} MB`;
  return `${(n / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

function fmtDur(sec: number): string {
  const m = Math.round(sec / 60);
  if (m < 60) return `${m} min`;
  return `${(m / 60).toFixed(1)} hr`;
}

const fmtShortDay = (ymd: string) => {
  const [y, m, d] = ymd.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString(undefined, { month: "short", day: "numeric", timeZone: "UTC" });
};

function timeAgo(iso: string): string {
  const s = Math.max(0, (Date.now() - Date.parse(iso)) / 1000);
  if (s < 45) return "just now";
  if (s < 3600) return `${Math.round(s / 60)}m ago`;
  if (s < 86400) return `${Math.round(s / 3600)}h ago`;
  if (s < 86400 * 7) return `${Math.round(s / 86400)}d ago`;
  return new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric" });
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

function formatFirstError(err: unknown): string {
  if (!err) return "Validation error";
  if (typeof err === "string") return err.slice(0, 120);
  if (typeof err === "object") {
    const o = err as Record<string, unknown>;
    const msg = o.message ?? o.error ?? o.rule;
    if (msg) return String(msg).slice(0, 120);
  }
  return JSON.stringify(err).slice(0, 120);
}

// ---------------------------------------------------------------- charts & sections

function buildDailyChart(ov: AdminOverview): HTMLElement {
  const labels: Record<DailyMetric, string> = {
    active_users: "Active users",
    editions: "Editions",
    build_runs: "Build runs",
    signals: "Signals",
    new_users: "New users",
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
  const { users, monetization, content, pipeline, storage, surfaces, derived } = ov;
  const paidAnnual = monetization.stripe_annual + monetization.app_store_annual + monetization.play_annual;
  const paidLifetime = monetization.stripe_lifetime + monetization.app_store_lifetime + monetization.play_lifetime;
  const buildTone = derived.build_window_success_rate_pct === null ? "" : derived.build_window_success_rate_pct >= 90 ? "ok" : derived.build_window_success_rate_pct >= 70 ? "warn" : "bad";

  const kpi = (label: string, value: string, sub: (HTMLElement | string)[], badge?: HTMLElement | null) =>
    el(
      "div",
      { class: "panel admin-kpi" },
      el("div", { class: "row", style: "justify-content: space-between" }, el("span", { class: "admin-kpi-label" }, label), badge ?? null),
      el("div", { class: "admin-kpi-value mono" }, value),
      el("div", { class: "admin-kpi-sub muted small" }, ...sub)
    );

  return el(
    "div",
    { class: "admin-kpi-grid" },
    kpi("G2 Digest Users", fmtNum(users.total), [`+${fmtNum(users.new_7d)} in 7d · +${fmtNum(users.new_30d)} in 30d`], deltaPill(derived.new_7d_delta_pct, " 7d")),
    kpi("Active Users (MAU)", fmtNum(users.mau), [`DAU ${fmtNum(users.dau)} · WAU ${fmtNum(users.wau)} · DAU/MAU ${fmtPct(derived.dau_mau_pct)}`], derived.wau_mau_pct !== null ? el("span", { class: "admin-pill accent" }, `WAU/MAU ${fmtPct(derived.wau_mau_pct)}`) : null),
    kpi(
      "Paying G2 Digest Pro",
      fmtNum(monetization.paying_pro),
      [
        `Est. ARR ${fmtUsd(derived.revenue_estimate.est_arr_usd)} (${paidAnnual} yr) · Lifetime ${fmtUsd(derived.revenue_estimate.est_lifetime_gross_usd)} (${paidLifetime})`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `${fmtPct(derived.paid_conversion_total_pct)} of users · ${monetization.active_grants} comped · ${monetization.lapsed_paid} lapsed`),
      ],
      derived.paid_conversion_mau_pct !== null ? el("span", { class: "admin-pill ok" }, `${fmtPct(derived.paid_conversion_mau_pct)} of MAU`) : null
    ),
    kpi(
      "Editions & Pipeline",
      fmtNum(content.editions_total),
      [
        `+${fmtNum(content.editions_window)} in ${ov.window_days}d · avg ${derived.avg_cards_per_edition} cards & ${fmtDur(derived.avg_audio_sec_per_edition)}`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `${fmtNum(pipeline.runs_window)} runs (${fmtNum(pipeline.runs_window_error)} errors) · ${fmtDur(Number(content.audio_sec_total))} total audio`),
      ],
      derived.build_window_success_rate_pct !== null ? el("span", { class: `admin-pill ${buildTone}` }, `${fmtPct(derived.build_window_success_rate_pct)} pass`) : null
    ),
    kpi(
      "Audio Storage",
      fmtBytes(storage.audio_bytes),
      [
        `${fmtNum(storage.audio_files)} audio files across ${fmtNum(storage.users_with_audio)} users`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `Avg ${fmtBytes(derived.avg_storage_per_user_bytes)}/user · ${fmtNum(content.cards_total)} total cards`),
      ]
    ),
    kpi(
      "Connected Surfaces",
      fmtNum(surfaces.glasses_total + surfaces.feeds_total + surfaces.tokens_total),
      [
        `${fmtNum(surfaces.glasses_total)} glasses (${fmtNum(surfaces.glasses_active_30d)} active) · ${fmtNum(surfaces.feeds_total)} feeds`,
        el("div", { class: "tiny muted", style: "margin-top: 2px" }, `${fmtNum(surfaces.tokens_total)} MCP tokens · ${fmtNum(surfaces.push_ios_prod + surfaces.push_ios_sandbox)} iOS · ${fmtNum(surfaces.push_android)} Android`),
      ]
    )
  );
}

function buildFunnelAndMonetization(ov: AdminOverview): HTMLElement {
  const { funnel, monetization, derived } = ov;
  const base = Math.max(1, funnel.total_users);
  const steps = [
    { label: "Total G2 Digest users", count: funnel.total_users },
    { label: "Configured a brief", count: funnel.configured_brief },
    { label: "Published ≥1 edition", count: funnel.published_edition },
    { label: "Paired glasses, feed, or push", count: funnel.paired_surface },
    { label: "Paying G2 Digest Pro", count: funnel.paying_pro },
  ];

  const funnelPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Activation & conversion funnel"),
    el("p", { class: "muted small", style: "margin-bottom: 14px" }, "Share of G2 Digest users reaching each lifecycle milestone."),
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
    ["Pro Grants (comped)", fmtNum(monetization.active_grants), "Active rows in g2digest.pro_grants"],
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

function buildAgentsAndSignals(ov: AdminOverview): HTMLElement {
  const { build_agents, signal_mix, content, languages, guide_versions } = ov;

  const agentsPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Build agents & pipeline"),
    build_agents.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact" },
            el("thead", {}, el("tr", {}, el("th", {}, "Agent"), el("th", { class: "num" }, `${ov.window_days}d`), el("th", { class: "num" }, "OK"), el("th", { class: "num" }, "Err"), el("th", { class: "num" }, "Users"))),
            el("tbody", {}, ...build_agents.map((a) => el("tr", {}, el("td", { class: "small" }, a.agent), el("td", { class: "num mono" }, fmtNum(a.runs_window)), el("td", { class: "num mono" }, fmtNum(a.ok_total)), el("td", { class: `num mono ${a.error_total > 0 ? "bad" : "muted"}` }, fmtNum(a.error_total)), el("td", { class: "num mono" }, fmtNum(a.unique_users)))))
          )
        )
      : el("p", { class: "muted small" }, "No build runs logged yet."),
    guide_versions.length
      ? el(
          "div",
          { style: "margin-top: 14px" },
          el("h3", {}, "Guide versions"),
          el("div", { class: "row tight" }, ...guide_versions.map((g) => el("span", { class: "admin-pill" }, `${g.guide_version}: ${fmtNum(g.editions)}`)))
        )
      : null
  );

  const signalRows = signal_mix.length
    ? tableWrap(
        el(
          "table",
          { class: "admin-table compact", style: "margin-bottom: 14px" },
          el("thead", {}, el("tr", {}, el("th", {}, "Reader signal"), el("th", { class: "num" }, `${ov.window_days}d`), el("th", { class: "num" }, "All"))),
          el("tbody", {}, ...signal_mix.map((s) => el("tr", {}, el("td", { class: "mono small" }, s.signal), el("td", { class: "num mono" }, fmtNum(s.count_window)), el("td", { class: "num mono muted" }, fmtNum(s.count_total)))))
        )
      )
    : el("p", { class: "muted small", style: "margin-bottom: 14px" }, "No reader signals recorded yet.");

  const engagementPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Reader engagement & locales"),
    signalRows,
    el(
      "div",
      { class: "admin-stat-list" },
      el("div", { class: "admin-stat-row" }, el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, "Editions by status"), el("span", { class: "mono small" }, `${fmtNum(content.editions_published)} pub`)), el("div", { class: "tiny muted" }, `${fmtNum(content.editions_draft)} draft · ${fmtNum(content.editions_scheduled)} scheduled · ${fmtNum(content.briefs_total)} configured briefs`)),
      el("div", { class: "admin-stat-row" }, el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, "Bookmarks & shares"), el("span", { class: "mono small" }, `${fmtNum(content.bookmarks_total)} bookmarks`)), el("div", { class: "tiny muted" }, `${fmtNum(content.shares_active)}/${fmtNum(content.shares_total)} active share links`)),
      el("div", { class: "admin-stat-row" }, el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, "Languages"), el("span", { class: "tiny muted" }, languages.map((l) => `${l.language} (${l.users})`).join(" · ") || "—")))
    )
  );

  return el("div", { class: "admin-grid-2" }, agentsPanel, engagementPanel);
}

// ---------------------------------------------------------------- user directory & detail

function filterAndSortUsers(users: AdminUser[]): AdminUser[] {
  const q = state.search.trim().toLowerCase();
  const now = Date.now();
  return users
    .filter((u) => {
      if (q && !`${u.email ?? ""} ${u.user_id} ${u.language} ${u.provider}`.toLowerCase().includes(q)) return false;
      switch (state.filter) {
        case "paying": return u.plan.pro && u.plan.source !== "grant" && u.plan.environment === "production";
        case "grant": return u.plan.pro && u.plan.source === "grant";
        case "free": return !u.plan.pro;
        case "active_7d": return now - Date.parse(u.last_active_at) <= 7 * 86400_000;
        case "active_30d": return now - Date.parse(u.last_active_at) <= 30 * 86400_000;
        case "publishers": return u.editions_total > 0;
        case "glasses": return u.glasses_count > 0;
        case "admins": return u.is_admin;
        default: return true;
      }
    })
    .sort((a, b) => {
      switch (state.sort) {
        case "audio_bytes": return b.audio_bytes - a.audio_bytes;
        case "last_active_at": return Date.parse(b.last_active_at) - Date.parse(a.last_active_at);
        case "builds_30d": return b.builds_30d - a.builds_30d;
        case "first_seen_at": return Date.parse(b.first_seen_at) - Date.parse(a.first_seen_at);
        case "editions_total":
        default: return b.editions_total - a.editions_total || Date.parse(b.last_active_at) - Date.parse(a.last_active_at);
      }
    });
}

function exportUsersCsv(users: AdminUser[]) {
  const cols = ["user_id", "email", "provider", "is_admin", "plan_pro", "plan_source", "plan_tier", "plan_until", "language", "first_seen_at", "last_active_at", "editions_total", "editions_30d", "cards_total", "audio_bytes", "builds_30d", "build_errors_30d", "signals_30d", "bookmarks_count", "glasses_count", "feeds_count", "tokens_count", "ios_devices", "android_devices"];
  const esc = (v: unknown) => { const s = v == null ? "" : String(v); return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; };
  const lines = [cols.join(","), ...users.map((u) => [u.user_id, u.email ?? "", u.provider, u.is_admin, u.plan.pro, u.plan.source ?? "", u.plan.tier ?? "", u.plan.until ?? "", u.language, u.first_seen_at, u.last_active_at, u.editions_total, u.editions_30d, u.cards_total, u.audio_bytes, u.builds_30d, u.build_errors_30d, u.signals_30d, u.bookmarks_count, u.glasses_count, u.feeds_count, u.tokens_count, u.ios_devices, u.android_devices].map(esc).join(","))];
  const url = URL.createObjectURL(new Blob([lines.join("\n") + "\n"], { type: "text/csv;charset=utf-8" }));
  const a = el("a", { href: url, download: `g2digest-users-${new Date().toISOString().slice(0, 10)}.csv` });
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
  const copyProBtn = u.email ? el("button", { class: "btn sm", type: "button", onclick: () => copyText(`scripts/grant_pro.sh g2digest ${u.email}`, copyProBtn!) }, "Copy Pro grant CLI") : null;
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
        el("div", {}, el("h2", { style: "margin: 0 0 4px" }, d.user.email ?? "(no email)"), el("div", { class: "tiny mono muted" }, d.user.user_id), el("div", { class: "tiny muted", style: "margin-top: 4px" }, `${d.user.provider} · HEJI joined ${fmtDate(d.user.created_at)} · First seen ${fmtDate(u.first_seen_at)} · Last active ${timeAgo(u.last_active_at)}`)),
        el("div", { class: "row tight" }, el("span", { class: `admin-pill ${plan.tone}` }, plan.text), d.user.is_admin ? el("span", { class: "admin-pill warn" }, "Admin") : null)
      ),
      el(
        "div",
        { class: "admin-detail-stats" },
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Editions"), el("div", { class: "mono small" }, `${fmtNum(u.editions_total)} (${fmtNum(u.editions_30d)} in 30d)`), el("div", { class: "tiny muted" }, `${fmtNum(u.cards_total)} cards · ${fmtDur(Number(u.audio_sec_total))}`)),
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Audio storage"), el("div", { class: "mono small" }, fmtBytes(u.audio_bytes)), el("div", { class: "tiny muted" }, `${fmtNum(u.audio_files)} files`)),
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Brief"), el("div", { class: "mono small" }, d.brief ? `v${d.brief.brief_version} · ${d.brief.section_count} sections` : "Not configured"), el("div", { class: "tiny muted" }, `${d.profile?.language ?? "en"} · ${d.profile?.delivery?.time ?? "07:00"}`)),
        el("div", { class: "panel" }, el("div", { class: "tiny muted" }, "Surfaces"), el("div", { class: "mono small" }, `${u.glasses_count} G2 · ${u.feeds_count} feed · ${u.tokens_count} MCP`), el("div", { class: "tiny muted" }, `${d.push_devices.ios} iOS · ${d.push_devices.android} And · ${d.shares_active} shares`))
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
        { style: "margin-top: 14px" },
        el("h3", {}, `Recent editions (${d.editions.length})`),
        d.editions.length
          ? tableWrap(
              el(
                "table",
                { class: "admin-table compact" },
                el("thead", {}, el("tr", {}, el("th", {}, "Date"), el("th", {}, "Title"), el("th", {}, "Status"), el("th", { class: "num" }, "Cards"), el("th", { class: "num" }, "Audio"))),
                el("tbody", {}, ...d.editions.slice(0, 12).map((e) => el("tr", {}, el("td", { class: "mono small" }, e.date), el("td", { class: "small" }, e.title), el("td", {}, el("span", { class: "admin-pill" }, e.status)), el("td", { class: "num mono small" }, fmtNum(e.total_cards)), el("td", { class: "num mono small" }, fmtDur(Number(e.total_audio_sec))))))
              )
            )
          : el("p", { class: "muted small" }, "No editions published yet.")
      ),
      d.build_runs.length
        ? el(
            "div",
            { style: "margin-top: 14px" },
            el("h3", {}, `Recent build runs (${d.build_runs.length})`),
            tableWrap(
              el(
                "table",
                { class: "admin-table compact" },
                el("thead", {}, el("tr", {}, el("th", {}, "Action"), el("th", {}, "Date"), el("th", {}, "Status"), el("th", {}, "Agent"), el("th", {}, "When"))),
                el("tbody", {}, ...d.build_runs.slice(0, 10).map((b) => el("tr", {}, el("td", { class: "mono small" }, b.action), el("td", { class: "mono small" }, b.edition_date ?? "—"), el("td", {}, el("span", { class: `admin-pill ${b.status === "ok" ? "ok" : "bad"}` }, b.status === "ok" ? "ok" : `${b.error_count} err`)), el("td", { class: "small muted" }, b.agent_name ?? "—"), el("td", { class: "tiny muted" }, timeAgo(b.created_at)))))
              )
            )
          )
        : null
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
    { id: "publishers", label: "Publishers" },
    { id: "glasses", label: "Glasses" },
    { id: "admins", label: "Admins" },
  ];

  const searchInput = el("input", { type: "search", placeholder: "Search email, ID, or language…", value: state.search, class: "admin-search" });
  const sortSelect = el(
    "select",
    { class: "admin-sort", "aria-label": "Sort users" },
    el("option", { value: "editions_total" }, "Sort: Editions"),
    el("option", { value: "audio_bytes" }, "Sort: Audio storage"),
    el("option", { value: "last_active_at" }, "Sort: Last active"),
    el("option", { value: "builds_30d" }, "Sort: Builds (30d)"),
    el("option", { value: "first_seen_at" }, "Sort: Joined")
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
      el("div", {}, el("h2", { style: "margin: 0" }, "Users & usage"), countNote),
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
    el("p", { class: "tiny muted", style: "margin: 10px 0 0" }, "Tap any user to inspect their editions, build runs, audio storage, and billing.")
  );
}

function paintUsersTable(usersData: AdminUsersResponse, host: HTMLElement, countNote: HTMLElement) {
  const rows = filterAndSortUsers(usersData.users);
  countNote.textContent = `Showing ${fmtNum(rows.length)} of ${fmtNum(usersData.total)} G2 Digest users`;
  if (!rows.length) {
    host.replaceChildren(el("p", { class: "muted small", style: "padding: 20px 0; text-align: center" }, "No users match the current filter."));
    return;
  }
  host.replaceChildren(
    el(
      "table",
      { class: "admin-table admin-users-table" },
      el("thead", {}, el("tr", {}, el("th", {}, "User"), el("th", {}, "Plan"), el("th", { class: "num" }, "Editions"), el("th", { class: "num" }, "Audio"), el("th", { class: "num" }, "Builds (30d)"), el("th", { class: "num" }, "Surfaces"), el("th", {}, "Activity"))),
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
              el("div", { class: "row tight" }, el("strong", { class: "small user-email" }, u.email ?? "(no email)"), u.is_admin ? el("span", { class: "admin-pill warn" }, "Admin") : null),
              el("div", { class: "tiny muted" }, `${u.provider} · ${u.language} · joined ${fmtDate(u.first_seen_at)}`)
            ),
            el("td", { "data-label": "Plan" }, el("span", { class: `admin-pill ${plan.tone}` }, plan.text), u.plan.until ? el("div", { class: "tiny muted" }, `until ${fmtDate(u.plan.until)}`) : null),
            el("td", { "data-label": "Editions", class: "num mono small" }, el("div", {}, fmtNum(u.editions_total)), el("div", { class: "tiny muted" }, `${fmtNum(u.editions_30d)} in 30d · ${fmtNum(u.cards_total)} cards`)),
            el("td", { "data-label": "Audio", class: "num mono small" }, el("div", {}, fmtBytes(u.audio_bytes)), el("div", { class: "tiny muted" }, `${fmtNum(u.audio_files)} files`)),
            el("td", { "data-label": "Builds (30d)", class: "num mono small" }, el("div", {}, fmtNum(u.builds_30d)), el("div", { class: `tiny ${u.build_errors_30d > 0 ? "bad" : "muted"}` }, u.build_errors_30d > 0 ? `${u.build_errors_30d} errors` : `${u.signals_30d} signals`)),
            el("td", { "data-label": "Surfaces", class: "num mono tiny muted" }, el("div", {}, `${u.glasses_count} G2 · ${u.feeds_count} feed`), el("div", {}, `${u.tokens_count} MCP · ${u.ios_devices + u.android_devices} push`)),
            el("td", { "data-label": "Last active", class: "small" }, timeAgo(u.last_active_at))
          );
        })
      )
    )
  );
}

function buildOpsWatch(ov: AdminOverview): HTMLElement {
  const storagePanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Top audio storage & build errors"),
    el("h3", {}, `Top storage users (${ov.top_storage.length})`),
    ov.top_storage.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact", style: "margin-bottom: 14px" },
            el("thead", {}, el("tr", {}, el("th", {}, "Account"), el("th", { class: "num" }, "Editions"), el("th", { class: "num" }, "Files"), el("th", { class: "num" }, "Audio"))),
            el("tbody", {}, ...ov.top_storage.map((s) => el("tr", {}, el("td", { class: "small" }, s.email ?? s.user_id.slice(0, 8)), el("td", { class: "num mono small" }, fmtNum(s.editions_count)), el("td", { class: "num mono small" }, fmtNum(s.audio_files)), el("td", { class: "num mono small" }, fmtBytes(s.audio_bytes)))))
          )
        )
      : el("p", { class: "muted small", style: "margin-bottom: 14px" }, "No audio storage recorded yet."),
    el("h3", {}, `Recent failed builds (${ov.failed_builds.length})`),
    ov.failed_builds.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact" },
            el("thead", {}, el("tr", {}, el("th", {}, "Account"), el("th", {}, "Action"), el("th", {}, "Error"), el("th", {}, "When"))),
            el("tbody", {}, ...ov.failed_builds.slice(0, 8).map((b) => el("tr", {}, el("td", { class: "small" }, b.email ?? b.user_id.slice(0, 8)), el("td", { class: "mono tiny" }, `${b.action}${b.edition_date ? ` ${b.edition_date}` : ""}`), el("td", { class: "tiny bad" }, formatFirstError(b.first_error)), el("td", { class: "tiny muted" }, timeAgo(b.created_at)))))
          )
        )
      : el("p", { class: "small" }, el("span", { class: "admin-pill ok" }, "No recent build errors"))
  );

  const billingPanel = el(
    "section",
    { class: "panel admin-card" },
    el("h2", {}, "Billing events & Pro grants"),
    el("h3", {}, `Recent billing events (${ov.recent_billing_events.length})`),
    ov.recent_billing_events.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact", style: "margin-bottom: 14px" },
            el("thead", {}, el("tr", {}, el("th", {}, "Event"), el("th", {}, "Account"), el("th", {}, "When"))),
            el("tbody", {}, ...ov.recent_billing_events.slice(0, 10).map((e) => el("tr", {}, el("td", { class: "tiny mono" }, e.type), el("td", { class: "small muted" }, e.email ?? (e.user_id ? e.user_id.slice(0, 8) : "—")), el("td", { class: "tiny muted" }, timeAgo(e.received_at)))))
          )
        )
      : el("p", { class: "muted small", style: "margin-bottom: 14px" }, "No billing events recorded yet."),
    el("h3", {}, `Pro grants (${ov.pro_grants.length})`),
    ov.pro_grants.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact", style: "margin-bottom: 12px" },
            el("thead", {}, el("tr", {}, el("th", {}, "Email"), el("th", {}, "Status"), el("th", {}, "Note"))),
            el("tbody", {}, ...ov.pro_grants.map((g) => el("tr", {}, el("td", { class: "small mono" }, g.email), el("td", {}, el("span", { class: `admin-pill ${g.active ? "ok" : ""}` }, g.active ? (g.until ? `until ${fmtDate(g.until)}` : "for good") : "expired")), el("td", { class: "small muted" }, g.note ?? "—"))))
          )
        )
      : el("p", { class: "muted small", style: "margin-bottom: 12px" }, "No Pro grants."),
    el("div", { class: "tiny muted admin-cli-note" }, "CLI: ", el("code", {}, "projects/g2digest/scripts/make_admin.sh <email>"), " · ", el("code", {}, "scripts/grant_pro.sh g2digest <email>"))
  );

  return el("div", { class: "admin-grid-2" }, storagePanel, billingPanel);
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
        el("div", {}, el("h1", { style: "margin: 0" }, "G2 Digest Admin"), el("p", { class: "muted small", style: "margin: 4px 0 0" }, `Product & business metrics · updated ${timeAgo(ov.generated_at)} · ${ov.users.admins} ${ov.users.admins === 1 ? "admin" : "admins"}`)),
        el("div", { class: "row tight" }, windowControl, el("button", { class: "btn sm", type: "button", onclick: () => void load() }, "Refresh"))
      ),
      buildKpiStrip(ov),
      buildDailyChart(ov),
      buildFunnelAndMonetization(ov),
      buildAgentsAndSignals(ov),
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
      el("p", { class: "muted" }, "This dashboard is restricted to G2 Digest admins. Admin access is granted manually through the repository CLI."),
      el("div", { class: "row", style: "margin-top: 16px" }, el("a", { class: "btn primary", href: "/" }, "Back to Home"))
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
