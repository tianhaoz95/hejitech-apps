// Folio Admin Dashboard (/admin/): business, product, monetization, usage, and operational metrics.
// Accessible only to signed-in accounts present in folio.admins (granted via make_admin.sh).
import { agentBadge, api, ApiError, copyText, el, requireSession, spinner, timeAgo, toast } from "./common.ts";

const root = document.getElementById("app")!;

interface AdminOverview {
  generated_at: string;
  window_days: number;
  current_period: string;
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
    active_grants: number;
    lapsed_paid: number;
    sandbox_active: number;
    billing_customers: number;
  };
  usage: {
    current_month: { period: string; requests: number; api_requests: number; mcp_requests: number; active_users: number };
    prev_month: { period: string; requests: number; api_requests: number; mcp_requests: number; active_users: number };
    all_time_requests: number;
    all_time_api_requests: number;
    all_time_mcp_requests: number;
    monthly_series: { period: string; requests: number; api_requests: number; mcp_requests: number; active_users: number }[];
  };
  storage: {
    total_bytes: number;
    text_bytes: number;
    binary_bytes: number;
    live_data_bytes: number;
    blob_count: number;
    binary_blob_count: number;
    live_data_artifacts: number;
  };
  content: {
    artifacts_total: number;
    artifacts_link: number;
    artifacts_private: number;
    artifacts_forked: number;
    artifacts_with_tags: number;
    versions_total: number;
    versions_window: number;
    suggestions_total: number;
    suggestions_open: number;
    suggestions_accepted: number;
    suggestions_rejected: number;
    suggestions_withdrawn: number;
    comments_total: number;
    comments_resolved: number;
    comments_unresolved: number;
    events_total: number;
    events_window: number;
    favorites_total: number;
  };
  collaboration: {
    shared_artifacts: number;
    memberships_total: number;
    invites_total: number;
    invites_active: number;
    invite_uses_total: number;
  };
  surfaces: {
    users_with_tokens: number;
    tokens_total: number;
    tokens_active_30d: number;
    users_with_push: number;
    push_devices_prod: number;
    push_devices_sandbox: number;
    users_with_webhooks: number;
    webhooks_total: number;
    webhooks_failing: number;
    webhooks_paused: number;
  };
  funnel: {
    total_users: number;
    created_artifact: number;
    used_mcp: number;
    collaborated: number;
    paying_pro: number;
  };
  daily_series: {
    date: string;
    active_users: number;
    new_users: number;
    artifacts: number;
    versions: number;
    events: number;
    comments: number;
    suggestions: number;
  }[];
  top_agents: { agent: string; via: string; events_window: number; events_total: number; unique_users: number }[];
  via_mix: { via: string; events_window: number; events_total: number }[];
  top_artifacts: {
    slug: string;
    title: string;
    owner_id: string;
    owner_email: string | null;
    visibility: string;
    head_version: number;
    storage_bytes: number;
    updated_at: string;
  }[];
  failing_webhooks: {
    id: string;
    user_id: string;
    email: string | null;
    url: string;
    failures: number;
    last_status: number | null;
    last_error: string | null;
    last_sent_at: string | null;
  }[];
  recent_billing_events: {
    id: string;
    type: string;
    user_id: string | null;
    email: string | null;
    received_at: string;
  }[];
  pro_grants: {
    email: string;
    until: string | null;
    note: string | null;
    granted_at: string;
    active: boolean;
  }[];
  derived: {
    dau_mau_pct: number | null;
    wau_mau_pct: number | null;
    paid_conversion_total_pct: number | null;
    paid_conversion_mau_pct: number | null;
    mcp_request_share_pct: number | null;
    new_7d_delta_pct: number | null;
    new_30d_delta_pct: number | null;
    requests_mom_pct: number | null;
    suggestion_accept_rate_pct: number | null;
    avg_artifacts_per_user: number;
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
    source: "stripe" | "app_store" | "grant" | null;
    tier: "annual" | "lifetime" | null;
    environment: string | null;
    until: string | null;
    had_purchase: boolean;
    grant_note: string | null;
  };
  artifacts_owned: number;
  artifacts_link: number;
  artifacts_shared_in: number;
  favorites: number;
  versions: number;
  storage_bytes: number;
  live_data_bytes: number;
  requests_month: number;
  api_requests_month: number;
  mcp_requests_month: number;
  requests_total: number;
  api_requests_total: number;
  mcp_requests_total: number;
  events_30d: number;
  events_total: number;
  comments_total: number;
  suggestions_total: number;
  tokens_count: number;
  push_devices_count: number;
  webhooks_count: number;
  webhooks_failing: number;
  top_agent: string | null;
  utilization: {
    artifacts_pct: number;
    storage_pct: number;
    requests_pct: number;
    max_pct: number;
    near_limit: boolean;
  };
}

interface AdminUsersResponse {
  period: string;
  total: number;
  near_limit_free_count: number;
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
  retention: { max_artifacts: number | null; max_versions: number | null; updated_at: string } | null;
  purchases: {
    id: string;
    source: string;
    product: string;
    tier: string;
    environment: string;
    expires_at: string | null;
    revoked_at: string | null;
    signed_at: string;
    updated_at: string;
  }[];
  grant: { email: string; until: string | null; note: string | null; granted_at: string } | null;
  monthly_history: { period: string; requests: number; api_requests: number; mcp_requests: number }[];
  artifacts: {
    slug: string;
    title: string;
    visibility: string;
    head_version: number;
    tags: string[];
    max_versions: number | null;
    created_at: string;
    updated_at: string;
    storage_bytes: number;
    has_live_data: boolean;
    member_count: number;
  }[];
  tokens: { id: string; name: string; created_at: string; last_used_at: string | null }[];
  push_devices: {
    environment: string;
    notify_suggestions: boolean;
    notify_comments: boolean;
    notify_edits: boolean;
    created_at: string;
    last_sent_at: string | null;
  }[];
  webhooks: {
    id: string;
    url: string;
    kinds: string[];
    include_agents: boolean;
    last_status: number | null;
    last_error: string | null;
    last_sent_at: string | null;
    failures: number;
    created_at: string;
  }[];
  agents: { agent: string; via: string; events_total: number; last_used_at: string }[];
  recent_events: {
    id: number;
    kind: string;
    agent: string;
    via: string;
    summary: string;
    created_at: string;
    artifact_slug: string | null;
    artifact_title: string | null;
  }[];
}

type DailyMetric = "active_users" | "events" | "versions" | "new_users" | "artifacts";
type UserFilter = "all" | "paying" | "grant" | "free" | "near_limit" | "active_7d" | "active_30d" | "admins";
type UserSort = "requests_month" | "storage_bytes" | "artifacts_owned" | "last_active_at" | "events_30d" | "first_seen_at";

const state = {
  days: 30,
  dailyMetric: "active_users" as DailyMetric,
  search: "",
  filter: "all" as UserFilter,
  sort: "requests_month" as UserSort,
  overview: null as AdminOverview | null,
  usersData: null as AdminUsersResponse | null,
};

// ---------------------------------------------------------------- formatting helpers

function fmtNum(n: number): string {
  return Math.round(n).toLocaleString();
}

function fmtCompact(n: number): string {
  if (n >= 1_000_000) return `${(n / 1_000_000).toFixed(1)}M`;
  if (n >= 10_000) return `${(n / 1_000).toFixed(1)}k`;
  return Math.round(n).toLocaleString();
}

function fmtBytes(n: number): string {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(n < 10 * 1024 ? 1 : 0)} KB`;
  if (n < 1024 * 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(n < 10 * 1024 * 1024 ? 1 : 0)} MB`;
  return `${(n / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

function fmtUsd(n: number): string {
  return new Intl.NumberFormat("en-US", { style: "currency", currency: "USD", maximumFractionDigits: n % 1 === 0 ? 0 : 2 }).format(n);
}

function fmtPct(v: number | null): string {
  return v === null ? "—" : `${v.toFixed(1)}%`;
}

function fmtDate(iso: string | null | undefined): string {
  if (!iso) return "—";
  return new Date(iso).toLocaleDateString(undefined, { month: "short", day: "numeric", year: "numeric" });
}

function fmtShortDay(ymd: string): string {
  const [y, m, d] = ymd.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString(undefined, { month: "short", day: "numeric", timeZone: "UTC" });
}

function fmtPeriodLabel(ym: string): string {
  const [y, m] = ym.split("-").map(Number);
  return new Date(Date.UTC(y, m - 1, 1)).toLocaleDateString(undefined, { month: "short", year: "2-digit", timeZone: "UTC" });
}

function deltaPill(delta: number | null, suffix = ""): HTMLElement | null {
  if (delta === null) return null;
  const sign = delta > 0 ? "+" : "";
  const cls = delta > 0 ? "ok" : delta < 0 ? "bad" : "";
  return el("span", { class: `pill ${cls}` }, `${sign}${delta.toFixed(1)}%${suffix}`);
}

function svgEl<K extends keyof SVGElementTagNameMap>(tag: K, attrs: Record<string, string | number> = {}): SVGElementTagNameMap[K] {
  const node = document.createElementNS("http://www.w3.org/2000/svg", tag);
  for (const [k, v] of Object.entries(attrs)) node.setAttribute(k, String(v));
  return node;
}

function tableWrap(table: HTMLElement): HTMLElement {
  return el("div", { class: "admin-table-wrap" }, table);
}

function planLabel(u: AdminUser): { text: string; tone: string } {
  if (!u.plan.pro) return { text: u.plan.had_purchase ? "Free (lapsed)" : "Free", tone: u.plan.had_purchase ? "warn" : "" };
  const tier = u.plan.tier === "lifetime" ? "Lifetime" : "Annual";
  if (u.plan.source === "grant") return { text: `Pro · Grant`, tone: "accent" };
  const src = u.plan.source === "app_store" ? "App Store" : "Stripe";
  const envNote = u.plan.environment && u.plan.environment !== "production" ? " (sandbox)" : "";
  return { text: `Pro · ${src} ${tier}${envNote}`, tone: envNote ? "warn" : "ok" };
}

// ---------------------------------------------------------------- charts (inline SVG)

function buildDailyChart(ov: AdminOverview): HTMLElement {
  const metricLabels: Record<DailyMetric, string> = {
    active_users: "Active users",
    events: "Events",
    versions: "Versions",
    new_users: "New users",
    artifacts: "Artifacts",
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
      ? `${state.dailyMetric === "active_users" ? "Peak" : "Total"}: ${fmtNum(state.dailyMetric === "active_users" ? values[peakIdx] : totalVal)}${
          state.dailyMetric === "active_users" && series[peakIdx] ? ` on ${fmtShortDay(series[peakIdx].date)}` : ` in ${ov.window_days}d`
        }`
      : "No data"
  );

  const W = 560;
  const H = 186;
  const padL = 34;
  const padR = 10;
  const padT = 14;
  const padB = 26;
  const innerW = W - padL - padR;
  const innerH = H - padT - padB;
  const svg = svgEl("svg", { viewBox: `0 0 ${W} ${H}`, class: "admin-chart-svg", role: "img", "aria-label": `${metricLabels[state.dailyMetric]} daily chart` });

  // Horizontal gridlines + Y labels
  for (const frac of [0, 0.5, 1]) {
    const y = padT + innerH * (1 - frac);
    svg.append(svgEl("line", { x1: padL, x2: W - padR, y1: y, y2: y, class: "chart-grid" }));
    const label = svgEl("text", { x: padL - 6, y: y + 4, "text-anchor": "end", class: "chart-axis" });
    label.textContent = fmtCompact(Math.round(maxVal * frac));
    svg.append(label);
  }

  const n = Math.max(1, series.length);
  const step = innerW / n;
  const barW = Math.max(2, Math.min(18, step * 0.68));
  const fillClass = state.dailyMetric === "new_users" ? "chart-bar coral" : state.dailyMetric === "artifacts" ? "chart-bar ok" : "chart-bar accent";

  series.forEach((pt, i) => {
    const v = pt[state.dailyMetric];
    const h = v > 0 ? Math.max(2, (v / maxVal) * innerH) : 0;
    const x = padL + i * step + (step - barW) / 2;
    const y = padT + innerH - h;
    const bar = svgEl("rect", { x, y, width: barW, height: h, rx: Math.min(3, barW / 2), class: fillClass });
    const title = svgEl("title");
    title.textContent = `${fmtShortDay(pt.date)}: ${fmtNum(v)} ${metricLabels[state.dailyMetric].toLowerCase()}`;
    bar.append(title);
    bar.addEventListener("mouseenter", () => {
      readout.textContent = `${fmtShortDay(pt.date)} · ${fmtNum(v)} ${metricLabels[state.dailyMetric].toLowerCase()}`;
    });
    svg.append(bar);
  });

  // X axis labels (first, middle, last)
  if (series.length > 0) {
    const idxs = [...new Set([0, Math.floor((series.length - 1) / 2), series.length - 1])];
    for (const idx of idxs) {
      const x = padL + idx * step + step / 2;
      const anchor = idx === 0 ? "start" : idx === series.length - 1 ? "end" : "middle";
      const tx = svgEl("text", { x, y: H - 6, "text-anchor": anchor, class: "chart-axis" });
      tx.textContent = fmtShortDay(series[idx].date);
      svg.append(tx);
    }
  }

  const switcher = el(
    "div",
    { class: "segmented", role: "radiogroup", "aria-label": "Daily chart metric" },
    ...(Object.keys(metricLabels) as DailyMetric[]).map((key) =>
      el(
        "button",
        {
          type: "button",
          role: "radio",
          "aria-checked": String(state.dailyMetric === key),
          onclick: () => {
            state.dailyMetric = key;
            paintDashboard();
          },
        },
        metricLabels[key]
      )
    )
  );

  return el(
    "section",
    { class: "panel flat admin-card" },
    el(
      "div",
      { class: "admin-card-head" },
      el("div", {}, el("h2", { style: "margin: 0" }, `Daily activity (${ov.window_days}d)`), readout),
      switcher
    ),
    svg
  );
}

function buildMonthlyRequestsChart(
  series: { period: string; requests: number; api_requests: number; mcp_requests: number; active_users?: number }[],
  titleText = "Monthly requests (MCP vs API)"
): HTMLElement {
  const maxVal = Math.max(1, ...series.map((m) => m.requests));
  const W = 560;
  const H = 186;
  const padL = 40;
  const padR = 10;
  const padT = 14;
  const padB = 26;
  const innerW = W - padL - padR;
  const innerH = H - padT - padB;
  const svg = svgEl("svg", { viewBox: `0 0 ${W} ${H}`, class: "admin-chart-svg", role: "img", "aria-label": titleText });

  for (const frac of [0, 0.5, 1]) {
    const y = padT + innerH * (1 - frac);
    svg.append(svgEl("line", { x1: padL, x2: W - padR, y1: y, y2: y, class: "chart-grid" }));
    const label = svgEl("text", { x: padL - 6, y: y + 4, "text-anchor": "end", class: "chart-axis" });
    label.textContent = fmtCompact(Math.round(maxVal * frac));
    svg.append(label);
  }

  const n = Math.max(1, series.length);
  const step = innerW / n;
  const barW = Math.min(44, step * 0.54);
  const readout = el(
    "span",
    { class: "muted small mono" },
    `6-month total: ${fmtNum(series.reduce((s, m) => s + m.requests, 0))} req`
  );

  series.forEach((m, i) => {
    const x = padL + i * step + (step - barW) / 2;
    const totalH = m.requests > 0 ? Math.max(2, (m.requests / maxVal) * innerH) : 0;
    const mcpH = m.requests > 0 ? (m.mcp_requests / m.requests) * totalH : 0;
    const apiH = Math.max(0, totalH - mcpH);

    const g = svgEl("g");
    const tip = `${fmtPeriodLabel(m.period)}: ${fmtNum(m.requests)} total (${fmtNum(m.mcp_requests)} MCP · ${fmtNum(m.api_requests)} API${
      m.active_users !== undefined ? ` · ${fmtNum(m.active_users)} active users` : ""
    })`;
    const tEl = svgEl("title");
    tEl.textContent = tip;
    g.append(tEl);

    if (apiH > 0) {
      g.append(svgEl("rect", { x, y: padT + innerH - apiH, width: barW, height: apiH, rx: 2, class: "chart-bar muted-bar" }));
    }
    if (mcpH > 0) {
      g.append(svgEl("rect", { x, y: padT + innerH - totalH, width: barW, height: mcpH, rx: 2, class: "chart-bar accent" }));
    }
    g.addEventListener("mouseenter", () => {
      readout.textContent = tip;
    });
    svg.append(g);

    const tx = svgEl("text", { x: x + barW / 2, y: H - 6, "text-anchor": "middle", class: "chart-axis" });
    tx.textContent = fmtPeriodLabel(m.period);
    svg.append(tx);
  });

  return el(
    "section",
    { class: "panel flat admin-card" },
    el(
      "div",
      { class: "admin-card-head" },
      el("div", {}, el("h2", { style: "margin: 0" }, titleText), readout),
      el(
        "div",
        { class: "row tight tiny muted" },
        el("span", { class: "legend-swatch accent" }),
        "MCP agents",
        el("span", { class: "legend-swatch muted-bar", style: "margin-left: 8px" }),
        "Web & apps"
      )
    ),
    svg
  );
}

// ---------------------------------------------------------------- sections

function buildKpiStrip(ov: AdminOverview, usersData: AdminUsersResponse): HTMLElement {
  const { users, monetization, usage, storage, content, derived } = ov;
  const paidAnnual = monetization.stripe_annual + monetization.app_store_annual;
  const paidLifetime = monetization.stripe_lifetime + monetization.app_store_lifetime;

  const kpi = (label: string, value: string, sub: (HTMLElement | string)[], badge?: HTMLElement | null, onClick?: () => void) =>
    el(
      "div",
      { class: `panel flat admin-kpi${onClick ? " clickable" : ""}`, onclick: onClick },
      el("div", { class: "row", style: "justify-content: space-between" }, el("span", { class: "admin-kpi-label" }, label), badge ?? null),
      el("div", { class: "admin-kpi-value mono" }, value),
      el("div", { class: "admin-kpi-sub muted small" }, ...sub)
    );

  const nearLimitCount = usersData.near_limit_free_count;

  return el(
    "div",
    { class: "admin-kpi-grid" },
    kpi(
      "Folio Users",
      fmtNum(users.total),
      [`+${fmtNum(users.new_7d)} in 7d · +${fmtNum(users.new_30d)} in 30d`],
      deltaPill(derived.new_7d_delta_pct, " 7d")
    ),
    kpi(
      "Active Users (MAU)",
      fmtNum(users.mau),
      [`DAU ${fmtNum(users.dau)} · WAU ${fmtNum(users.wau)} · DAU/MAU ${fmtPct(derived.dau_mau_pct)}`],
      derived.wau_mau_pct !== null ? el("span", { class: "pill accent" }, `WAU/MAU ${fmtPct(derived.wau_mau_pct)}`) : null
    ),
    kpi(
      "Paying Folio Pro",
      fmtNum(monetization.paying_pro),
      [
        `Est. ARR ${fmtUsd(derived.revenue_estimate.est_arr_usd)} (${paidAnnual} yr) · Lifetime ${fmtUsd(derived.revenue_estimate.est_lifetime_gross_usd)} (${paidLifetime})`,
        el("div", { class: "tiny faint", style: "margin-top: 2px" }, `${fmtPct(derived.paid_conversion_total_pct)} of users · ${monetization.active_grants} comped · ${monetization.lapsed_paid} lapsed`),
      ],
      derived.paid_conversion_mau_pct !== null ? el("span", { class: "pill ok" }, `${fmtPct(derived.paid_conversion_mau_pct)} of MAU`) : null
    ),
    kpi(
      `Requests (${usage.current_month.period})`,
      fmtCompact(usage.current_month.requests),
      [
        `${fmtCompact(usage.current_month.mcp_requests)} MCP (${fmtPct(derived.mcp_request_share_pct)}) · ${fmtCompact(usage.current_month.api_requests)} API`,
        el("div", { class: "tiny faint", style: "margin-top: 2px" }, `${fmtNum(usage.current_month.active_users)} active accounts · ${fmtCompact(usage.all_time_requests)} all-time`),
      ],
      deltaPill(derived.requests_mom_pct, " MoM")
    ),
    kpi(
      "Storage Footprint",
      fmtBytes(storage.total_bytes),
      [
        `${fmtBytes(storage.text_bytes)} text · ${fmtBytes(storage.binary_bytes)} binaries · ${fmtBytes(storage.live_data_bytes)} live data`,
        el("div", { class: "tiny faint", style: "margin-top: 2px" }, `Avg ${fmtBytes(derived.avg_storage_per_user_bytes)}/user · ${fmtNum(storage.blob_count)} blobs`),
      ]
    ),
    kpi(
      "Upgrade Pressure",
      fmtNum(nearLimitCount),
      [
        `Free accounts ≥70% of artifact, storage, or request limit`,
        el("div", { class: "tiny faint", style: "margin-top: 2px" }, `${fmtNum(content.artifacts_total)} artifacts · ${fmtNum(content.versions_total)} versions`),
      ],
      nearLimitCount > 0 ? el("span", { class: "pill warn" }, "View list ↓") : el("span", { class: "pill" }, "All clear"),
      () => {
        state.filter = "near_limit";
        paintDashboard();
        document.getElementById("admin-users-section")?.scrollIntoView({ behavior: "smooth" });
      }
    )
  );
}

function buildFunnelAndMonetization(ov: AdminOverview): HTMLElement {
  const { funnel, monetization, derived } = ov;
  const base = Math.max(1, funnel.total_users);
  const steps = [
    { label: "Total Folio users", count: funnel.total_users, tone: "accent" },
    { label: "Created ≥1 artifact", count: funnel.created_artifact, tone: "accent" },
    { label: "Connected an agent (MCP)", count: funnel.used_mcp, tone: "accent" },
    { label: "Collaborated or shared", count: funnel.collaborated, tone: "coral" },
    { label: "Paying Folio Pro", count: funnel.paying_pro, tone: "ok" },
  ];

  const funnelPanel = el(
    "section",
    { class: "panel flat admin-card" },
    el("h2", {}, "Activation & conversion funnel"),
    el("p", { class: "muted small", style: "margin-bottom: 14px" }, "Share of Folio users reaching each product milestone."),
    el(
      "div",
      { class: "stack", style: "gap: 12px" },
      ...steps.map((s) => {
        const share = funnel.total_users > 0 ? (s.count / base) * 100 : 0;
        return el(
          "div",
          {},
          el(
            "div",
            { class: "row", style: "justify-content: space-between; margin-bottom: 4px" },
            el("span", { class: "small" }, s.label),
            el("span", { class: "small mono" }, `${fmtNum(s.count)} (${share.toFixed(1)}%)`)
          ),
          el("div", { class: "meter" }, el("div", { class: `meter-fill ${s.tone}`, style: `width: ${Math.min(100, share)}%` }))
        );
      })
    )
  );

  const monRows: [string, string, string][] = [
    ["Stripe · Annual", fmtNum(monetization.stripe_annual), fmtUsd(monetization.stripe_annual * derived.revenue_estimate.annual_price_usd) + "/yr est."],
    ["Stripe · Lifetime", fmtNum(monetization.stripe_lifetime), fmtUsd(monetization.stripe_lifetime * derived.revenue_estimate.lifetime_price_usd) + " gross est."],
    ["App Store · Annual", fmtNum(monetization.app_store_annual), fmtUsd(monetization.app_store_annual * derived.revenue_estimate.annual_price_usd) + "/yr est."],
    ["App Store · Lifetime", fmtNum(monetization.app_store_lifetime), fmtUsd(monetization.app_store_lifetime * derived.revenue_estimate.lifetime_price_usd) + " gross est."],
    ["Pro Grants (comped)", fmtNum(monetization.active_grants), "Active rows in folio.pro_grants"],
    ["Lapsed Paid", fmtNum(monetization.lapsed_paid), "Former production buyers no longer active"],
    ["Sandbox Active", fmtNum(monetization.sandbox_active), "Test purchases (excluded from paying Pro)"],
    ["Stripe Customers", fmtNum(monetization.billing_customers), "Accounts that opened Stripe checkout/portal"],
  ];

  const monPanel = el(
    "section",
    { class: "panel flat admin-card" },
    el("h2", {}, "Monetization & plan mix"),
    tableWrap(
      el(
        "table",
        { class: "admin-table compact" },
        el("thead", {}, el("tr", {}, el("th", {}, "Segment"), el("th", { class: "num" }, "Count"), el("th", {}, "Notes"))),
        el(
          "tbody",
          {},
          ...monRows.map(([name, count, note]) =>
            el("tr", {}, el("td", {}, name), el("td", { class: "num mono" }, count), el("td", { class: "muted small" }, note))
          )
        )
      )
    ),
    el(
      "p",
      { class: "tiny faint", style: "margin: 10px 0 0" },
      `Revenue figures multiply active production rows by US list prices ($${derived.revenue_estimate.annual_price_usd}/yr, $${derived.revenue_estimate.lifetime_price_usd} lifetime). Check Stripe and App Store Connect for net payouts.`
    )
  );

  return el("div", { class: "admin-grid-2" }, funnelPanel, monPanel);
}

function buildAgentsAndAdoption(ov: AdminOverview): HTMLElement {
  const { top_agents, via_mix, content, collaboration, surfaces, derived } = ov;
  const viaTotal = via_mix.reduce((s, v) => s + v.events_window, 0);

  const viaBar = el(
    "div",
    { class: "admin-split-bar", style: "margin: 8px 0 14px" },
    ...via_mix.map((v) => {
      const pct = viaTotal > 0 ? (v.events_window / viaTotal) * 100 : 0;
      const cls = v.via === "mcp" ? "accent" : v.via === "web" ? "coral" : "ok";
      return el("div", { class: `split-seg ${cls}`, style: `width: ${pct}%`, title: `${v.via}: ${fmtNum(v.events_window)} (${pct.toFixed(1)}%)` });
    })
  );

  const agentsPanel = el(
    "section",
    { class: "panel flat admin-card" },
    el(
      "div",
      { class: "row", style: "justify-content: space-between; margin-bottom: 6px" },
      el("h2", { style: "margin: 0" }, "Agents & surfaces"),
      el(
        "div",
        { class: "row tight tiny muted" },
        ...via_mix.map((v) => {
          const pct = viaTotal > 0 ? ((v.events_window / viaTotal) * 100).toFixed(0) : "0";
          return el("span", { class: "pill" }, `${v.via} ${pct}%`);
        })
      )
    ),
    viaTotal > 0 ? viaBar : null,
    top_agents.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact admin-agents-table" },
            el("thead", {}, el("tr", {}, el("th", {}, "Agent"), el("th", {}, "Via"), el("th", { class: "num" }, `${ov.window_days}d`), el("th", { class: "num" }, "All"), el("th", { class: "num" }, "Users"))),
            el(
              "tbody",
              {},
              ...top_agents.map((a) =>
                el(
                  "tr",
                  {},
                  el("td", { class: "agent-cell" }, agentBadge(a.agent)),
                  el("td", {}, el("span", { class: "pill" }, a.via)),
                  el("td", { class: "num mono" }, fmtNum(a.events_window)),
                  el("td", { class: "num mono muted" }, fmtNum(a.events_total)),
                  el("td", { class: "num mono" }, fmtNum(a.unique_users))
                )
              )
            )
          )
        )
      : el("p", { class: "muted small" }, "No agent events recorded yet.")
  );

  const adoptionStats: [string, string, string][] = [
    ["Artifacts", `${fmtNum(content.artifacts_total)}`, `${fmtNum(content.artifacts_link)} link-shared · ${fmtNum(content.artifacts_private)} private · ${fmtNum(content.artifacts_forked)} forks · avg ${derived.avg_artifacts_per_user}/user`],
    ["Versions", `${fmtNum(content.versions_total)}`, `${fmtNum(content.versions_window)} committed in last ${ov.window_days}d · ${fmtNum(ov.storage.live_data_artifacts)} using live data`],
    ["Suggestions", `${fmtNum(content.suggestions_total)}`, `${fmtNum(content.suggestions_open)} open · ${fmtNum(content.suggestions_accepted)} accepted · ${fmtNum(content.suggestions_rejected)} rejected (${fmtPct(derived.suggestion_accept_rate_pct)} accept rate)`],
    ["Comments", `${fmtNum(content.comments_total)}`, `${fmtNum(content.comments_unresolved)} open · ${fmtNum(content.comments_resolved)} resolved · ${fmtNum(content.favorites_total)} favorites`],
    ["Collaboration", `${fmtNum(collaboration.shared_artifacts)} shared`, `${fmtNum(collaboration.memberships_total)} memberships · ${fmtNum(collaboration.invites_active)}/${fmtNum(collaboration.invites_total)} active invites (${fmtNum(collaboration.invite_uses_total)} uses)`],
    ["MCP Tokens", `${fmtNum(surfaces.tokens_total)}`, `${fmtNum(surfaces.tokens_active_30d)} active in 30d across ${fmtNum(surfaces.users_with_tokens)} users`],
    ["Push Devices", `${fmtNum(surfaces.push_devices_prod + surfaces.push_devices_sandbox)}`, `${fmtNum(surfaces.push_devices_prod)} prod · ${fmtNum(surfaces.push_devices_sandbox)} sandbox across ${fmtNum(surfaces.users_with_push)} users`],
    ["Webhooks", `${fmtNum(surfaces.webhooks_total)}`, `${fmtNum(surfaces.users_with_webhooks)} users · ${fmtNum(surfaces.webhooks_failing)} failing · ${fmtNum(surfaces.webhooks_paused)} paused`],
  ];

  const adoptionPanel = el(
    "section",
    { class: "panel flat admin-card" },
    el("h2", {}, "Product & ecosystem health"),
    el(
      "div",
      { class: "admin-stat-list" },
      ...adoptionStats.map(([label, primary, detail]) =>
        el(
          "div",
          { class: "admin-stat-row" },
          el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, label), el("span", { class: "mono small" }, primary)),
          el("div", { class: "tiny muted" }, detail)
        )
      )
    )
  );

  return el("div", { class: "admin-grid-2" }, agentsPanel, adoptionPanel);
}

// ---------------------------------------------------------------- user directory & detail

function filterAndSortUsers(users: AdminUser[]): AdminUser[] {
  const q = state.search.trim().toLowerCase();
  const now = Date.now();
  const filtered = users.filter((u) => {
    if (q) {
      const hay = `${u.email ?? ""} ${u.user_id} ${u.top_agent ?? ""} ${u.provider}`.toLowerCase();
      if (!hay.includes(q)) return false;
    }
    switch (state.filter) {
      case "paying":
        return u.plan.pro && u.plan.source !== "grant" && u.plan.environment === "production";
      case "grant":
        return u.plan.pro && u.plan.source === "grant";
      case "free":
        return !u.plan.pro;
      case "near_limit":
        return u.utilization.near_limit;
      case "active_7d":
        return now - Date.parse(u.last_active_at) <= 7 * 86400_000;
      case "active_30d":
        return now - Date.parse(u.last_active_at) <= 30 * 86400_000;
      case "admins":
        return u.is_admin;
      default:
        return true;
    }
  });

  return filtered.sort((a, b) => {
    switch (state.sort) {
      case "storage_bytes":
        return b.storage_bytes - a.storage_bytes;
      case "artifacts_owned":
        return b.artifacts_owned - a.artifacts_owned;
      case "last_active_at":
        return Date.parse(b.last_active_at) - Date.parse(a.last_active_at);
      case "first_seen_at":
        return Date.parse(b.first_seen_at) - Date.parse(a.first_seen_at);
      case "events_30d":
        return b.events_30d - a.events_30d;
      case "requests_month":
      default:
        return b.requests_month - a.requests_month || b.events_30d - a.events_30d;
    }
  });
}

function exportUsersCsv(users: AdminUser[], period: string) {
  const cols = [
    "user_id",
    "email",
    "provider",
    "is_admin",
    "plan_pro",
    "plan_source",
    "plan_tier",
    "plan_until",
    "first_seen_at",
    "last_active_at",
    "artifacts_owned",
    "artifacts_link",
    "artifacts_shared_in",
    "versions",
    "storage_bytes",
    "requests_month",
    "api_requests_month",
    "mcp_requests_month",
    "requests_total",
    "events_30d",
    "events_total",
    "top_agent",
    "tokens_count",
    "push_devices_count",
    "webhooks_count",
    "near_limit",
  ];
  const esc = (v: unknown) => {
    const s = v === null || v === undefined ? "" : String(v);
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  const lines = [
    cols.join(","),
    ...users.map((u) =>
      [
        u.user_id,
        u.email ?? "",
        u.provider,
        u.is_admin,
        u.plan.pro,
        u.plan.source ?? "",
        u.plan.tier ?? "",
        u.plan.until ?? "",
        u.first_seen_at,
        u.last_active_at,
        u.artifacts_owned,
        u.artifacts_link,
        u.artifacts_shared_in,
        u.versions,
        u.storage_bytes,
        u.requests_month,
        u.api_requests_month,
        u.mcp_requests_month,
        u.requests_total,
        u.events_30d,
        u.events_total,
        u.top_agent ?? "",
        u.tokens_count,
        u.push_devices_count,
        u.webhooks_count,
        u.utilization.near_limit,
      ]
        .map(esc)
        .join(",")
    ),
  ];
  const blob = new Blob([lines.join("\n") + "\n"], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = el("a", { href: url, download: `folio-users-${period}.csv` });
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 4000);
  toast(`Exported ${users.length} users`);
}

async function openUserDetail(u: AdminUser) {
  const dlg = el("dialog", { class: "admin-dialog" });
  const close = () => {
    dlg.close();
    dlg.remove();
  };
  const body = el("div", { class: "dialog-body" }, spinner());
  const foot = el(
    "div",
    { class: "dialog-foot" },
    el("button", { class: "btn secondary small", type: "button", onclick: () => void copyText(u.user_id, "User ID copied") }, "Copy user ID"),
    u.email ? el("button", { class: "btn secondary small", type: "button", onclick: () => void copyText(`scripts/grant_pro.sh folio ${u.email}`, "Grant Pro command copied") }, "Copy Pro grant CLI") : null,
    el("button", { class: "btn primary small", type: "button", onclick: close }, "Close")
  );
  dlg.append(body, foot);
  dlg.addEventListener("cancel", () => dlg.remove());
  dlg.addEventListener("click", (ev) => {
    if (ev.target === dlg) close();
  });
  document.body.append(dlg);
  dlg.showModal();

  try {
    const d = await api<AdminUserDetail>(`/api/admin/users/${encodeURIComponent(u.user_id)}`);
    const plan = planLabel(u);
    body.replaceChildren(
      el(
        "div",
        {},
        el(
          "div",
          { class: "row", style: "justify-content: space-between; align-items: start; margin-bottom: 14px" },
        el(
          "div",
          {},
          el("h2", { style: "margin: 0 0 4px" }, d.user.email ?? "(no email)"),
          el("div", { class: "tiny mono muted" }, d.user.user_id),
          el("div", { class: "tiny muted", style: "margin-top: 4px" }, `Provider: ${d.user.provider} · HEJI joined ${fmtDate(d.user.created_at)} · Folio first seen ${fmtDate(u.first_seen_at)} · Last active ${timeAgo(u.last_active_at)}`)
        ),
        el(
          "div",
          { class: "row tight" },
          el("span", { class: `pill ${plan.tone}` }, plan.text),
          d.user.is_admin ? el("span", { class: "pill coral" }, "Admin") : null
        )
      ),
      el(
        "div",
        { class: "admin-detail-stats" },
        el("div", { class: "panel flat" }, el("div", { class: "tiny muted" }, "Requests (month)"), el("div", { class: "mono" }, `${fmtNum(u.requests_month)} (${u.utilization.requests_pct}%)`), el("div", { class: "tiny faint" }, `${fmtNum(u.mcp_requests_month)} MCP · ${fmtNum(u.api_requests_month)} API`)),
        el("div", { class: "panel flat" }, el("div", { class: "tiny muted" }, "Storage"), el("div", { class: "mono" }, `${fmtBytes(u.storage_bytes)} (${u.utilization.storage_pct}%)`), el("div", { class: "tiny faint" }, `${fmtBytes(u.live_data_bytes)} live data`)),
        el("div", { class: "panel flat" }, el("div", { class: "tiny muted" }, "Artifacts"), el("div", { class: "mono" }, `${fmtNum(u.artifacts_owned)} owned (${u.utilization.artifacts_pct}%)`), el("div", { class: "tiny faint" }, `${fmtNum(u.versions)} versions · ${fmtNum(u.artifacts_shared_in)} shared-in`)),
        el("div", { class: "panel flat" }, el("div", { class: "tiny muted" }, "Retention"), el("div", { class: "mono" }, d.retention ? `${d.retention.max_artifacts ?? "∞"} art / ${d.retention.max_versions ?? "∞"} ver` : u.plan.pro ? "Default (unlimited)" : "Free preset (25 / 10)"), el("div", { class: "tiny faint" }, `${fmtNum(u.favorites)} favorites`))
      ),
      buildMonthlyRequestsChart(d.monthly_history, "6-month request history"),
      d.purchases.length || d.grant
        ? el(
            "div",
            { class: "side-section" },
            el("h3", {}, "Billing & grants"),
            d.grant
              ? el("p", { class: "small" }, el("span", { class: "pill accent" }, "Pro grant"), ` ${d.grant.until ? `until ${fmtDate(d.grant.until)}` : "for good"}${d.grant.note ? ` · ${d.grant.note}` : ""}`)
              : null,
            d.purchases.length
              ? tableWrap(
                  el(
                    "table",
                    { class: "admin-table compact" },
                    el("thead", {}, el("tr", {}, el("th", {}, "Source"), el("th", {}, "Tier"), el("th", {}, "Env"), el("th", {}, "Expires"), el("th", {}, "Revoked"))),
                    el(
                      "tbody",
                      {},
                      ...d.purchases.map((p) =>
                        el(
                          "tr",
                          {},
                          el("td", {}, p.source),
                          el("td", {}, p.tier),
                          el("td", {}, p.environment),
                          el("td", { class: "small mono" }, p.expires_at ? fmtDate(p.expires_at) : "Lifetime"),
                          el("td", { class: "small" }, p.revoked_at ? fmtDate(p.revoked_at) : "—")
                        )
                      )
                    )
                  )
                )
              : null
          )
        : null,
      el(
        "div",
        { class: "side-section" },
        el("h3", {}, `Owned artifacts (${d.artifacts.length}${u.artifacts_owned > d.artifacts.length ? ` of ${u.artifacts_owned}` : ""})`),
        d.artifacts.length
          ? tableWrap(
              el(
                "table",
                { class: "admin-table compact" },
                el("thead", {}, el("tr", {}, el("th", {}, "Artifact"), el("th", {}, "Vis"), el("th", { class: "num" }, "Ver"), el("th", { class: "num" }, "Size"), el("th", {}, "Updated"))),
                el(
                  "tbody",
                  {},
                  ...d.artifacts.map((a) =>
                    el(
                      "tr",
                      {},
                      el("td", {}, el("div", {}, a.title), el("div", { class: "tiny mono muted" }, `${a.slug}${a.has_live_data ? " · live data" : ""}${a.member_count > 0 ? ` · ${a.member_count} members` : ""}`)),
                      el("td", {}, el("span", { class: `pill ${a.visibility === "link" ? "accent" : ""}` }, a.visibility)),
                      el("td", { class: "num mono" }, fmtNum(a.head_version)),
                      el("td", { class: "num mono" }, fmtBytes(a.storage_bytes)),
                      el("td", { class: "small muted" }, timeAgo(a.updated_at))
                    )
                  )
                )
              )
            )
          : el("p", { class: "muted small" }, "No owned artifacts.")
      ),
      el(
        "div",
        { class: "admin-grid-2", style: "margin-top: 16px" },
        el(
          "div",
          {},
          el("h3", {}, `Agents (${d.agents.length})`),
          d.agents.length
            ? el(
                "div",
                { class: "stack", style: "gap: 6px" },
                ...d.agents.map((ag) =>
                  el(
                    "div",
                    { class: "row", style: "justify-content: space-between" },
                    agentBadge(ag.agent),
                    el("span", { class: "tiny mono muted" }, `${fmtNum(ag.events_total)} · ${ag.via} · ${timeAgo(ag.last_used_at)}`)
                  )
                )
              )
            : el("p", { class: "muted small" }, "No events yet.")
        ),
        el(
          "div",
          {},
          el("h3", {}, "Integrations"),
          el("p", { class: "small muted" }, `${d.tokens.length} MCP tokens · ${d.push_devices.length} push devices · ${d.webhooks.length} webhooks`),
          ...d.webhooks.map((w) =>
            el(
              "div",
              { class: "item", style: "margin-top: 6px" },
              el("div", { class: "tiny mono", style: "overflow-wrap: anywhere" }, w.url),
              el("div", { class: "tiny muted" }, `${w.failures > 0 ? `⚠ ${w.failures} failures (${w.last_error ?? w.last_status ?? "err"})` : "Healthy"} · ${w.last_sent_at ? `last sent ${timeAgo(w.last_sent_at)}` : "never sent"}`)
            )
          )
        )
      ),
      d.recent_events.length
        ? el(
            "div",
            { class: "side-section" },
            el("h3", {}, "Recent activity"),
            el(
              "div",
              { class: "list" },
              ...d.recent_events.slice(0, 10).map((ev) =>
                el(
                  "div",
                  { class: "feed-item" },
                  agentBadge(ev.agent),
                  el("div", { class: "what small" }, `${ev.summary}${ev.artifact_title ? ` — ${ev.artifact_title}` : ""}`),
                  el("span", { class: "when" }, timeAgo(ev.created_at))
                )
              )
            )
          )
        : null
      )
    );
  } catch (err) {
    body.replaceChildren(el("p", { class: "error" }, err instanceof Error ? err.message : "Failed to load user details."));
  }
}

function buildUsersSection(usersData: AdminUsersResponse): HTMLElement {
  const filters: { id: UserFilter; label: string }[] = [
    { id: "all", label: `All (${usersData.users.length})` },
    { id: "paying", label: "Paying Pro" },
    { id: "grant", label: "Pro Grant" },
    { id: "free", label: "Free" },
    { id: "near_limit", label: `Near limit (${usersData.near_limit_free_count})` },
    { id: "active_7d", label: "Active 7d" },
    { id: "active_30d", label: "Active 30d" },
    { id: "admins", label: "Admins" },
  ];

  const rows = filterAndSortUsers(usersData.users);

  const searchInput = el("input", {
    type: "search",
    placeholder: "Search email, user ID, agent, or provider…",
    value: state.search,
    class: "admin-search",
  });
  searchInput.addEventListener("input", () => {
    state.search = searchInput.value;
    paintUsersTableOnly(usersData, tableHost, countNote);
  });

  const sortSelect = el(
    "select",
    { class: "admin-sort", "aria-label": "Sort users" },
    el("option", { value: "requests_month" }, "Sort: Requests (month)"),
    el("option", { value: "storage_bytes" }, "Sort: Storage"),
    el("option", { value: "artifacts_owned" }, "Sort: Artifacts"),
    el("option", { value: "last_active_at" }, "Sort: Last active"),
    el("option", { value: "events_30d" }, "Sort: Events (30d)"),
    el("option", { value: "first_seen_at" }, "Sort: Joined Folio")
  ) as HTMLSelectElement;
  sortSelect.value = state.sort;
  sortSelect.addEventListener("change", () => {
    state.sort = sortSelect.value as UserSort;
    paintUsersTableOnly(usersData, tableHost, countNote);
  });

  const countNote = el("span", { class: "muted small" });
  const tableHost = el("div", { class: "admin-table-wrap" });
  paintUsersTableOnly(usersData, tableHost, countNote);

  return el(
    "section",
    { class: "panel flat admin-card", id: "admin-users-section" },
    el(
      "div",
      { class: "admin-card-head" },
      el("div", {}, el("h2", { style: "margin: 0" }, `Users & usage (${usersData.period})`), countNote),
      el(
        "div",
        { class: "admin-users-controls" },
        searchInput,
        el(
          "div",
          { class: "row tight admin-users-subcontrols" },
          sortSelect,
          el("button", { class: "btn secondary small", type: "button", onclick: () => exportUsersCsv(filterAndSortUsers(usersData.users), usersData.period) }, "Export CSV")
        )
      )
    ),
    el(
      "div",
      { class: "tag-bar", style: "margin-bottom: 12px" },
      ...filters.map((f) =>
        el(
          "button",
          {
            type: "button",
            class: "tag-chip",
            "aria-pressed": String(state.filter === f.id),
            onclick: () => {
              state.filter = f.id;
              paintDashboard();
            },
          },
          f.label
        )
      )
    ),
    tableHost,
    rows.length > 0 ? el("p", { class: "tiny faint", style: "margin: 10px 0 0" }, "Click any user row to inspect their 6-month request history, billing, artifacts, agents, and webhooks.") : null
  );
}

function paintUsersTableOnly(usersData: AdminUsersResponse, host: HTMLElement, countNote: HTMLElement) {
  const rows = filterAndSortUsers(usersData.users);
  countNote.textContent = `Showing ${fmtNum(rows.length)} of ${fmtNum(usersData.total)} Folio users`;

  if (!rows.length) {
    host.replaceChildren(el("div", { class: "empty small" }, "No users match the current filter."));
    return;
  }

  host.replaceChildren(
    el(
      "table",
      { class: "admin-table admin-users-table" },
      el(
        "thead",
        {},
        el(
          "tr",
          {},
          el("th", {}, "User"),
          el("th", {}, "Plan"),
          el("th", { class: "num" }, "Requests (mo)"),
          el("th", { class: "num" }, "Storage"),
          el("th", { class: "num" }, "Artifacts"),
          el("th", {}, "Activity & agent"),
          el("th", { class: "num" }, "Surfaces")
        )
      ),
      el(
        "tbody",
        {},
        ...rows.map((u) => {
          const plan = planLabel(u);
          const reqTone = u.utilization.requests_pct >= 95 ? "bad" : u.utilization.requests_pct >= 70 ? "warn" : "";
          const storeTone = u.utilization.storage_pct >= 95 ? "bad" : u.utilization.storage_pct >= 70 ? "warn" : "";
          return el(
            "tr",
            { class: "clickable-row", onclick: () => void openUserDetail(u) },
            el(
              "td",
              { class: "user-primary-cell" },
              el(
                "div",
                { class: "row tight" },
                el("strong", { class: "small user-email" }, u.email ?? "(no email)"),
                u.is_admin ? el("span", { class: "pill coral" }, "Admin") : null,
                u.utilization.near_limit ? el("span", { class: "pill warn" }, "Near limit") : null
              ),
              el("div", { class: "tiny faint" }, `${u.provider} · joined ${fmtDate(u.first_seen_at)}`)
            ),
            el(
              "td",
              { "data-label": "Plan" },
              el("span", { class: `pill ${plan.tone}` }, plan.text),
              u.plan.until ? el("div", { class: "tiny faint" }, `until ${fmtDate(u.plan.until)}`) : u.plan.grant_note ? el("div", { class: "tiny faint" }, u.plan.grant_note) : null
            ),
            el(
              "td",
              { class: "num", "data-label": "Requests (mo)" },
              el("div", { class: `mono small ${reqTone}` }, `${fmtNum(u.requests_month)}`),
              el("div", { class: "tiny faint mono" }, `${fmtCompact(u.mcp_requests_month)} MCP · ${fmtCompact(u.api_requests_month)} API (${u.utilization.requests_pct}%)`)
            ),
            el(
              "td",
              { class: "num", "data-label": "Storage" },
              el("div", { class: `mono small ${storeTone}` }, fmtBytes(u.storage_bytes)),
              el("div", { class: "tiny faint mono" }, `${u.utilization.storage_pct}% of limit`)
            ),
            el(
              "td",
              { class: "num", "data-label": "Artifacts" },
              el("div", { class: "mono small" }, `${fmtNum(u.artifacts_owned)} owned`),
              el("div", { class: "tiny faint mono" }, `${fmtNum(u.versions)} ver · ${fmtNum(u.artifacts_link)} link`)
            ),
            el(
              "td",
              { "data-label": "Activity" },
              el("div", { class: "small" }, `${timeAgo(u.last_active_at)} · ${fmtNum(u.events_30d)} ev/30d`),
              u.top_agent ? el("div", { style: "margin-top: 2px" }, agentBadge(u.top_agent)) : el("div", { class: "tiny faint" }, "No events")
            ),
            el(
              "td",
              { class: "num mono tiny muted", "data-label": "Surfaces" },
              el("div", {}, `${u.tokens_count} tok · ${u.push_devices_count} push`),
              el("div", { class: u.webhooks_failing > 0 ? "error" : "" }, `${u.webhooks_count} hooks${u.webhooks_failing > 0 ? ` (${u.webhooks_failing} fail)` : ""}`)
            )
          );
        })
      )
    )
  );
}

function buildOpsWatch(ov: AdminOverview): HTMLElement {
  const topArtifactsPanel = el(
    "section",
    { class: "panel flat admin-card" },
    el("h2", {}, "Largest artifacts (by storage)"),
    ov.top_artifacts.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact" },
            el("thead", {}, el("tr", {}, el("th", {}, "Artifact"), el("th", {}, "Owner"), el("th", { class: "num" }, "Ver"), el("th", { class: "num" }, "Size"))),
            el(
              "tbody",
              {},
              ...ov.top_artifacts.map((a) =>
                el(
                  "tr",
                  {},
                  el("td", {}, el("div", { class: "small" }, a.title), el("div", { class: "tiny mono muted" }, `${a.slug} · ${a.visibility}`)),
                  el("td", { class: "small muted" }, a.owner_email ?? a.owner_id.slice(0, 8)),
                  el("td", { class: "num mono small" }, fmtNum(a.head_version)),
                  el("td", { class: "num mono small" }, fmtBytes(a.storage_bytes))
                )
              )
            )
          )
        )
      : el("p", { class: "muted small" }, "No artifacts yet.")
  );

  const opsPanel = el(
    "section",
    { class: "panel flat admin-card" },
    el("h2", {}, "Operations, billing & grants"),
    el("h3", { style: "margin-top: 8px" }, `Webhook alerts (${ov.failing_webhooks.length})`),
    ov.failing_webhooks.length
      ? el(
          "div",
          { class: "stack", style: "gap: 6px; margin-bottom: 16px" },
          ...ov.failing_webhooks.map((w) =>
            el(
              "div",
              { class: "item" },
              el("div", { class: "row", style: "justify-content: space-between" }, el("strong", { class: "small" }, w.email ?? w.user_id.slice(0, 8)), el("span", { class: `pill ${w.failures >= 25 ? "bad" : "warn"}` }, `${w.failures} failures${w.failures >= 25 ? " (paused)" : ""}`)),
              el("div", { class: "tiny mono muted", style: "overflow-wrap: anywhere" }, w.url),
              el("div", { class: "tiny muted" }, `${w.last_error ?? (w.last_status ? `HTTP ${w.last_status}` : "Unknown error")}${w.last_sent_at ? ` · ${timeAgo(w.last_sent_at)}` : ""}`)
            )
          )
        )
      : el("p", { class: "small", style: "margin-bottom: 16px" }, el("span", { class: "pill ok" }, "All webhooks healthy")),

    el("h3", {}, `Recent billing events (${ov.recent_billing_events.length})`),
    ov.recent_billing_events.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact", style: "margin-bottom: 16px" },
            el("thead", {}, el("tr", {}, el("th", {}, "Event"), el("th", {}, "Account"), el("th", {}, "When"))),
            el(
              "tbody",
              {},
              ...ov.recent_billing_events.slice(0, 10).map((e) =>
                el(
                  "tr",
                  {},
                  el("td", { class: "tiny mono" }, e.type),
                  el("td", { class: "small muted" }, e.email ?? (e.user_id ? e.user_id.slice(0, 8) : "—")),
                  el("td", { class: "tiny muted" }, timeAgo(e.received_at))
                )
              )
            )
          )
        )
      : el("p", { class: "muted small", style: "margin-bottom: 16px" }, "No billing webhook events recorded yet."),

    el("h3", {}, `Pro grants (${ov.pro_grants.length})`),
    ov.pro_grants.length
      ? tableWrap(
          el(
            "table",
            { class: "admin-table compact", style: "margin-bottom: 14px" },
            el("thead", {}, el("tr", {}, el("th", {}, "Email"), el("th", {}, "Status"), el("th", {}, "Note"))),
            el(
              "tbody",
              {},
              ...ov.pro_grants.map((g) =>
                el(
                  "tr",
                  {},
                  el("td", { class: "small mono" }, g.email),
                  el("td", {}, el("span", { class: `pill ${g.active ? "ok" : ""}` }, g.active ? (g.until ? `until ${fmtDate(g.until)}` : "for good") : "expired")),
                  el("td", { class: "small muted" }, g.note ?? "—")
                )
              )
            )
          )
        )
      : el("p", { class: "muted small", style: "margin-bottom: 14px" }, "No Pro grants."),

    el(
      "div",
      { class: "tiny muted admin-cli-note" },
      "Manage via CLI: ",
      el("code", {}, "projects/folio/scripts/make_admin.sh <email>"),
      " · ",
      el("code", {}, "scripts/grant_pro.sh folio <email>")
    )
  );

  return el("div", { class: "admin-grid-2" }, topArtifactsPanel, opsPanel);
}

// ---------------------------------------------------------------- render & load

function paintDashboard() {
  const ov = state.overview;
  const usersData = state.usersData;
  if (!ov || !usersData) return;

  const windowControl = el(
    "div",
    { class: "segmented", role: "radiogroup", "aria-label": "Analytics time window" },
    ...[7, 30, 90].map((d) =>
      el(
        "button",
        {
          type: "button",
          role: "radio",
          "aria-checked": String(state.days === d),
          onclick: () => {
            if (state.days === d) return;
            state.days = d;
            void load();
          },
        },
        `${d}d`
      )
    )
  );

  const head = el(
    "div",
    { class: "page-head" },
    el(
      "div",
      {},
      el("h1", {}, "Folio Admin"),
      el("p", { class: "muted small", style: "margin: 4px 0 0" }, `Product & business metrics · updated ${timeAgo(ov.generated_at)} · ${ov.users.admins} ${ov.users.admins === 1 ? "admin" : "admins"}`)
    ),
    el("div", { class: "spacer" }),
    el(
      "div",
      { class: "row tight" },
      windowControl,
      el("button", { class: "btn secondary small", type: "button", onclick: () => void load() }, "Refresh")
    )
  );

  root.replaceChildren(
    el(
      "div",
      { class: "page admin-page" },
      head,
      buildKpiStrip(ov, usersData),
      el("div", { class: "admin-grid-2" }, buildDailyChart(ov), buildMonthlyRequestsChart(ov.usage.monthly_series)),
      buildFunnelAndMonetization(ov),
      buildAgentsAndAdoption(ov),
      buildUsersSection(usersData),
      buildOpsWatch(ov)
    )
  );
}

function showForbidden() {
  root.replaceChildren(
    el(
      "div",
      { class: "wrap narrow" },
      el(
        "div",
        { class: "panel signin" },
        el("h1", {}, "Admin access required"),
        el("p", { class: "muted" }, "This dashboard is restricted to Folio admins. Admin access is granted manually through the repository CLI."),
        el("div", { class: "row", style: "margin-top: 18px" }, el("a", { class: "btn primary", href: "/app/" }, "Back to Artifacts"))
      )
    )
  );
}

async function load() {
  root.replaceChildren(spinner());
  const s = await requireSession(root, () => void load(), "Sign in with an admin account to open the Folio business dashboard.");
  if (!s) return;
  try {
    const [ov, usersData] = await Promise.all([
      api<AdminOverview>(`/api/admin/overview?days=${state.days}`),
      api<AdminUsersResponse>("/api/admin/users?limit=500"),
    ]);
    state.overview = ov;
    state.usersData = usersData;
    paintDashboard();
  } catch (err) {
    if (err instanceof ApiError && err.status === 403) {
      showForbidden();
      return;
    }
    if (err instanceof ApiError && err.status === 401) {
      await requireSession(root, () => void load(), "Your session expired. Sign in again.");
      return;
    }
    root.replaceChildren(
      el(
        "div",
        { class: "page" },
        el("div", { class: "panel" }, el("h2", {}, "Could not load admin dashboard"), el("p", { class: "error" }, err instanceof Error ? err.message : "Unknown error"), el("button", { class: "btn secondary small", type: "button", style: "margin-top: 12px", onclick: () => void load() }, "Retry"))
      )
    );
  }
}

void load();
