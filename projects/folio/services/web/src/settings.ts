// Settings: your plan, appearance, connected agents (OAuth grants), agent tokens, webhooks (Pro),
// and deleting everything Folio keeps.
import { longDay, api, copyText, el, requireSession, spinner, timeAgo, toast } from "./common.ts";
import { getTheme, THEME_OPTIONS } from "./theme.ts";

const root = document.getElementById("app")!;

interface RetentionSettings {
  max_artifacts: number | null;
  max_versions: number | null;
}

interface UsageSummary {
  period: string;
  period_start: string;
  period_end: string;
  storage_bytes: number;
  storage_limit_bytes: number;
  requests: number;
  api_requests: number;
  mcp_requests: number;
  requests_limit: number;
  artifacts: number;
  favorite_artifacts: number;
  artifacts_limit: number;
  versions: number;
  saves: number;
  /** null with Pro. */
  saves_limit: number | null;
  /** Free plan: when its limits start, while that's ahead. */
  limits_start: string | null;
}

interface AccountSettingsResponse {
  retention: RetentionSettings;
  /** Free plan: the retention is a fixed preset and only Pro can change it. */
  retention_locked?: boolean;
  usage: UsageSummary;
  pruned?: { artifacts: number; versions: number };
}

function formatBytes(n: number): string {
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(n < 10 * 1024 ? 1 : 0)} KB`;
  if (n < 1024 * 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(n < 10 * 1024 * 1024 ? 1 : 0)} MB`;
  return `${(n / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

function formatPeriod(startIso: string, endIso: string): string {
  const start = new Date(startIso);
  const endInclusive = new Date(new Date(endIso).getTime() - 1);
  const fmt = new Intl.DateTimeFormat(undefined, { month: "short", day: "numeric", timeZone: "UTC" });
  const year = start.getUTCFullYear();
  return `${fmt.format(start)} – ${fmt.format(endInclusive)}, ${year}`;
}

function usageMeter(label: string, primary: string, detail: string, used: number, limit: number): HTMLElement {
  const ratio = limit > 0 ? Math.min(1, used / limit) : 0;
  const pct = Math.round(ratio * 100);
  const tone = ratio >= 0.95 ? " bad" : ratio >= 0.8 ? " warn" : "";
  return el(
    "div",
    { class: "usage-row" },
    el(
      "div",
      { class: "row", style: "justify-content: space-between; gap: 8px" },
      el("strong", {}, label),
      el("span", { class: "small mono" }, primary)
    ),
    el(
      "div",
      { class: "meter", role: "progressbar", "aria-label": label, "aria-valuenow": String(pct), "aria-valuemin": "0", "aria-valuemax": "100" },
      el("div", { class: `meter-fill${tone}`, style: `width: ${pct}%` })
    ),
    el("div", { class: "muted tiny" }, detail)
  );
}

function buildUsageSection(usage: UsageSummary): HTMLElement {
  const favNote = usage.favorite_artifacts > 0 ? ` · ${usage.favorite_artifacts} favorited (protected)` : "";
  return el(
    "section",
    { class: "section" },
    el(
      "div",
      { class: "row", style: "justify-content: space-between; align-items: baseline; margin-bottom: 10px" },
      el("h2", { style: "margin: 0" }, "Usage"),
      el("span", { class: "muted small" }, `Monthly · ${formatPeriod(usage.period_start, usage.period_end)}`)
    ),
    el(
      "div",
      { class: "list usage-list" },
      usageMeter(
        "Storage",
        `${formatBytes(usage.storage_bytes)} / ${formatBytes(usage.storage_limit_bytes)}`,
        `${usage.versions.toLocaleString()} stored ${usage.versions === 1 ? "version" : "versions"} across ${usage.artifacts.toLocaleString()} owned ${usage.artifacts === 1 ? "artifact" : "artifacts"}`,
        usage.storage_bytes,
        usage.storage_limit_bytes
      ),
      usageMeter(
        "Requests (this month)",
        `${usage.requests.toLocaleString()} / ${usage.requests_limit.toLocaleString()}`,
        `${usage.api_requests.toLocaleString()} web & app · ${usage.mcp_requests.toLocaleString()} MCP agents`,
        usage.requests,
        usage.requests_limit
      ),
      usageMeter(
        "Artifacts",
        `${usage.artifacts.toLocaleString()} / ${usage.artifacts_limit.toLocaleString()}`,
        `Owned artifacts${favNote}`,
        usage.artifacts,
        usage.artifacts_limit
      ),
      usageMeter(
        "Saves (this month)",
        usage.saves_limit === null ? usage.saves.toLocaleString() : `${usage.saves.toLocaleString()} / ${usage.saves_limit.toLocaleString()}`,
        "New versions of your artifacts, by you or any agent. Live data updates don't count.",
        usage.saves,
        usage.saves_limit ?? 0
      )
    ),
    usage.limits_start
      ? el("p", { class: "muted small" }, `The free plan's limits start on ${longDay(usage.limits_start)}. None of your artifacts will be deleted. `, el("a", { href: "/pro/" }, "Compare plans"))
      : el("span", {})
  );
}

async function render() {
  root.replaceChildren(spinner());
  const s = await requireSession(root, render);
  if (!s) return;
  const [grants, tokens, pro, hooks, acct] = await Promise.all([
    api<{ id: string; client_name: string | null; created_at: string }[]>("/api/grants"),
    api<{ id: string; name: string; created_at: string; last_used_at: string | null }[]>("/api/tokens"),
    api<{ pro: boolean; plan: string | null; until: string | null; artifacts: number; limits: { artifacts: number; webhooks: number } }>("/api/pro"),
    api<{ webhooks: Webhook[]; kinds: string[] }>("/api/webhooks"),
    api<AccountSettingsResponse>("/api/settings"),
  ]);
  const planSection = el(
    "section",
    { class: "section" },
    el("h2", {}, "Plan"),
    el(
      "div",
      { class: "list-row" },
      el(
        "div",
        {},
        el("strong", {}, pro.pro ? "Folio Pro" : "Free"),
        el("div", { class: "muted small" }, `${pro.artifacts} of ${pro.limits.artifacts.toLocaleString()} artifacts${pro.pro && pro.until ? ` · renews or ends ${new Date(pro.until).toLocaleDateString()}` : pro.pro && pro.plan === "lifetime" ? " · for good" : ""}`)
      ),
      el("span", { class: "spacer" }),
      el("a", { class: "btn secondary small", href: "/pro/" }, pro.pro ? "Your plan" : "See Pro")
    )
  );
  const usageHost = el("div", {}, buildUsageSection(acct.usage));

  const maxArtifactsInput = el("input", {
    type: "number",
    min: "1",
    max: "10000",
    step: "1",
    class: "retention-input",
    placeholder: "Unlimited",
    value: acct.retention.max_artifacts != null ? String(acct.retention.max_artifacts) : "",
    "aria-label": "Keep most recent artifacts",
  }) as HTMLInputElement;
  const maxVersionsInput = el("input", {
    type: "number",
    min: "1",
    max: "10000",
    step: "1",
    class: "retention-input",
    placeholder: "Unlimited",
    value: acct.retention.max_versions != null ? String(acct.retention.max_versions) : "",
    "aria-label": "Keep most recent versions per artifact",
  }) as HTMLInputElement;
  const locked = acct.retention_locked === true;
  if (locked) {
    maxArtifactsInput.disabled = true;
    maxVersionsInput.disabled = true;
  }
  const saveRetention = el("button", { class: "btn primary small", type: "button" }, "Save retention");
  const retentionAction = locked ? el("a", { class: "btn primary small", href: "/pro/" }, "Change with Folio Pro") : saveRetention;
  const retentionErr = el("p", { class: "error small", hidden: true });
  saveRetention.addEventListener("click", async () => {
    retentionErr.hidden = true;
    saveRetention.disabled = true;
    try {
      const res = await api<AccountSettingsResponse>("/api/settings", {
        method: "PATCH",
        json: {
          max_artifacts: maxArtifactsInput.value.trim() === "" ? null : Number(maxArtifactsInput.value.trim()),
          max_versions: maxVersionsInput.value.trim() === "" ? null : Number(maxVersionsInput.value.trim()),
        },
      });
      maxArtifactsInput.value = res.retention.max_artifacts != null ? String(res.retention.max_artifacts) : "";
      maxVersionsInput.value = res.retention.max_versions != null ? String(res.retention.max_versions) : "";
      usageHost.replaceChildren(buildUsageSection(res.usage));
      const parts: string[] = [];
      if (res.pruned?.artifacts) parts.push(`${res.pruned.artifacts} old ${res.pruned.artifacts === 1 ? "artifact" : "artifacts"}`);
      if (res.pruned?.versions) parts.push(`${res.pruned.versions} old ${res.pruned.versions === 1 ? "version" : "versions"}`);
      toast(parts.length ? `Saved · pruned ${parts.join(" and ")}` : "Retention settings saved");
    } catch (e) {
      retentionErr.textContent = (e as Error).message;
      retentionErr.hidden = false;
    } finally {
      saveRetention.disabled = false;
    }
  });

  const retentionSection = el(
    "section",
    { class: "section" },
    el("h2", {}, "Storage & retention"),
    el(
      "p",
      { class: "muted small" },
      locked
        ? "The free plan keeps the latest versions of each artifact and removes older ones automatically. Your artifacts are never deleted to make room. Folio Pro lets you choose, or keep everything."
        : "Automatically trim older artifacts and versions to save space. Leave blank to keep everything. Favorites are never deleted, but their old versions are trimmed."
    ),
    el(
      "div",
      { class: "list" },
      el(
        "div",
        { class: "list-row", style: "flex-wrap: wrap" },
        el(
          "div",
          { style: "flex: 1; min-width: 220px" },
          el("strong", {}, "Keep most recent artifacts"),
          el("div", { class: "muted small" }, "Favorites count toward this but are never deleted; the oldest others go first.")
        ),
        maxArtifactsInput
      ),
      el(
        "div",
        { class: "list-row", style: "flex-wrap: wrap" },
        el(
          "div",
          { style: "flex: 1; min-width: 220px" },
          el("strong", {}, "Keep most recent versions per artifact"),
          el("div", { class: "muted small" }, "Prunes older versions and their unused files on every artifact, favorites included.")
        ),
        maxVersionsInput
      )
    ),
    el("div", { class: "row", style: "margin-top: 10px" }, retentionAction),
    retentionErr
  );

  const currentTheme = getTheme();
  const appearanceSection = el(
    "section",
    { class: "section" },
    el("h2", {}, "Appearance"),
    el(
      "div",
      { class: "list" },
      el(
        "div",
        { class: "list-row", style: "flex-wrap: wrap" },
        el(
          "div",
          {},
          el("strong", {}, "Theme"),
          el("div", { class: "muted small" }, "Device follows your browser or system setting.")
        ),
        el("span", { class: "spacer" }),
        el(
          "div",
          { class: "segmented", role: "radiogroup", "aria-label": "Theme" },
          ...THEME_OPTIONS.map((opt) =>
            el(
              "button",
              {
                type: "button",
                role: "radio",
                "aria-checked": opt.value === currentTheme ? "true" : "false",
                "data-theme-choice": opt.value,
              },
              opt.label
            )
          )
        )
      )
    )
  );

  const hookSection = webhooksSection(hooks.webhooks, hooks.kinds, pro.pro);

  const grantList = el(
    "div",
    { class: "list" },
    grants.length
      ? grants.map((g) =>
          el(
            "div",
            { class: "list-row" },
            el("div", {}, el("strong", {}, g.client_name ?? "Unnamed agent"), el("div", { class: "muted small" }, `Connected ${timeAgo(g.created_at)}`)),
            el("span", { class: "spacer" }),
            el(
              "button",
              {
                class: "btn danger small",
                type: "button",
                onclick: async () => {
                  if (!confirm(`Disconnect ${g.client_name ?? "this agent"}? It will have to sign in again.`)) return;
                  await api(`/api/grants/${encodeURIComponent(g.id)}`, { method: "DELETE" });
                  toast("Disconnected");
                  render();
                },
              },
              "Disconnect"
            )
          )
        )
      : el("div", { class: "empty" }, "No agents connected yet. ", el("a", { href: "/connect/" }, "Connect one"), ".")
  );

  const tokenName = el("input", { placeholder: "Token name, e.g. My script", maxlength: 60 });
  const newToken = el("div", { hidden: true });
  const tokenList = el(
    "div",
    { class: "list" },
    tokens.length
      ? tokens.map((t) =>
          el(
            "div",
            { class: "list-row" },
            el("div", {}, el("strong", {}, t.name), el("div", { class: "muted small" }, `Made ${timeAgo(t.created_at)} · ${t.last_used_at ? `last used ${timeAgo(t.last_used_at)}` : "never used"}`)),
            el("span", { class: "spacer" }),
            el(
              "button",
              {
                class: "btn danger small",
                type: "button",
                onclick: async () => {
                  if (!confirm(`Delete the token "${t.name}"? Anything using it stops working.`)) return;
                  await api(`/api/tokens/${t.id}`, { method: "DELETE" });
                  render();
                },
              },
              "Delete"
            )
          )
        )
      : el("div", { class: "empty" }, "No tokens. Most agents sign in with OAuth and don't need one.")
  );
  const make = el("button", { class: "btn secondary", type: "button" }, "Make token");
  make.addEventListener("click", async () => {
    make.disabled = true;
    try {
      const r = await api<{ token: string }>("/api/tokens", { method: "POST", json: { name: tokenName.value || "Agent" } });
      newToken.hidden = false;
      newToken.replaceChildren(
        el(
          "div",
          { class: "panel flat", style: "margin-top: 12px" },
          el("strong", {}, "Copy it now: it won't be shown again."),
          el("pre", { style: "margin: 10px 0" }, el("code", {}, r.token)),
          el("div", { class: "row" }, el("button", { class: "btn secondary small", type: "button", onclick: () => copyText(r.token) }, "Copy token"), el("span", { class: "muted small" }, "Send it as Authorization: Bearer <token> to ", el("code", {}, `${location.origin}/mcp`)))
        )
      );
      tokenName.value = "";
    } finally {
      make.disabled = false;
    }
  });

  const del = el("button", { class: "btn danger", type: "button" }, "Delete my Folio data");
  del.addEventListener("click", async () => {
    const typed = prompt("This deletes every artifact you own (all versions, files, suggestions and comments), your memberships, tokens and agent connections. It can't be undone.\n\nType DELETE to confirm.");
    if (typed !== "DELETE") return;
    del.disabled = true;
    await api("/api/account", { method: "DELETE" });
    toast("Your Folio data was deleted");
    setTimeout(() => (location.href = "/"), 800);
  });

  root.replaceChildren(
    el(
      "div",
      { class: "page" },
      el("h1", {}, "Settings"),
      el("p", { class: "muted" }, `Signed in as ${s.user.email ?? "your account"}.`),
      planSection,
      usageHost,
      retentionSection,
      appearanceSection,
      el("section", { class: "section" }, el("h2", {}, "Connected agents"), el("p", { class: "muted small" }, "Agents that signed in to Folio with OAuth."), grantList),
      el(
        "section",
        { class: "section" },
        el("h2", {}, "Agent tokens"),
        el("p", { class: "muted small" }, "For agents and scripts that can't sign in with OAuth. A token can do everything a connected agent can."),
        tokenList,
        el("div", { class: "row", style: "margin-top: 10px; flex-wrap: nowrap" }, tokenName, make),
        newToken
      ),
      hookSection,
      el(
        "section",
        { class: "section" },
        el("h2", {}, "Delete my data"),
        el("p", { class: "muted small" }, "Removes everything Folio keeps for you. Your HEJI account itself stays, so other HEJI apps keep working."),
        del
      )
    )
  );
}
interface Webhook {
  id: string;
  url: string;
  artifact: string | null;
  kinds: string[];
  include_agents: boolean;
  last_status: number | null;
  last_error: string | null;
  last_sent_at: string | null;
  failures: number;
  paused: boolean;
}

const KIND_LABEL: Record<string, string> = {
  commented: "Comments",
  suggested: "New suggestions",
  suggestion_revised: "Revised suggestions",
  suggestion_accepted: "Accepted suggestions",
  suggestion_rejected: "Rejected suggestions",
  edited: "New versions",
  restored: "Restores",
  comment_resolved: "Resolved comments",
  created: "New artifacts",
  member_joined: "People joining",
};

/** Webhooks: Folio POSTs comments and suggestions to your own routine as they land (Pro). */
function webhooksSection(hooks: Webhook[], kinds: string[], pro: boolean): HTMLElement {
  const intro = el(
    "p",
    { class: "muted small" },
    "Folio sends a signed POST to your URL when someone comments or suggests a change, so your own routine, CI job or agent can answer right away. ",
    "Check the ",
    el("code", {}, "Folio-Signature"),
    " header (HMAC-SHA256 of ",
    el("code", {}, "<t>.<body>"),
    " with the secret). Agents can't add webhooks; they can wait for activity instead."
  );
  if (!pro && !hooks.length) {
    return el("section", { class: "section" }, el("h2", {}, "Webhooks"), intro, el("div", { class: "empty" }, "Webhooks are part of ", el("a", { href: "/pro/" }, "Folio Pro"), "."));
  }
  const list = el(
    "div",
    { class: "list" },
    hooks.length
      ? hooks.map((h) => {
          const state = h.paused
            ? `Paused after ${h.failures} failed deliveries · Test to resume`
            : h.last_sent_at
              ? `Last sent ${timeAgo(h.last_sent_at)} · ${h.last_error ?? `HTTP ${h.last_status}`}`
              : "Not sent yet";
          return el(
            "div",
            { class: "list-row" },
            el(
              "div",
              { style: "min-width: 0" },
              el("strong", { class: "webhook-secret" }, h.url),
              el("div", { class: "muted small" }, `${h.artifact ? `Only ${h.artifact}` : "All artifacts"} · ${h.kinds.map((k) => KIND_LABEL[k] ?? k).join(", ")}${h.include_agents ? " · agents' changes too" : ""}`),
              el("div", { class: "muted small" }, state)
            ),
            el("span", { class: "spacer" }),
            el(
              "button",
              {
                class: "btn secondary small",
                type: "button",
                onclick: async () => {
                  const r = await api<{ ok: boolean; status: number | null; error: string | null }>(`/api/webhooks/${h.id}/test`, { method: "POST" });
                  toast(r.ok ? `Delivered (HTTP ${r.status})` : `Failed: ${r.error ?? r.status}`, r.ok ? undefined : "error");
                  render();
                },
              },
              "Test"
            ),
            el(
              "button",
              {
                class: "btn danger small",
                type: "button",
                onclick: async () => {
                  if (!confirm(`Remove the webhook to ${h.url}?`)) return;
                  await api(`/api/webhooks/${h.id}`, { method: "DELETE" });
                  render();
                },
              },
              "Remove"
            )
          );
        })
      : el("div", { class: "empty" }, "No webhooks yet.")
  );
  const url = el("input", { type: "url", placeholder: "https://example.com/folio-hook" });
  const only = el("input", { placeholder: "Artifact link or slug (optional)", style: "max-width: 240px" });
  const checks = kinds.map((k) => {
    const box = el("input", { type: "checkbox", value: k }) as HTMLInputElement;
    box.checked = ["commented", "suggested", "suggestion_revised"].includes(k);
    return { k, box, label: el("label", { class: "small", style: "display: inline-flex; gap: 6px; align-items: center; margin: 4px 14px 4px 0" }, box, KIND_LABEL[k] ?? k) };
  });
  const agents = el("input", { type: "checkbox" }) as HTMLInputElement;
  const shown = el("div", { hidden: true });
  const add = el("button", { class: "btn secondary", type: "button" }, "Add webhook");
  add.addEventListener("click", async () => {
    add.disabled = true;
    try {
      const r = await api<{ secret: string }>("/api/webhooks", {
        method: "POST",
        json: { url: url.value, artifact: only.value.trim() || undefined, kinds: checks.filter((c) => c.box.checked).map((c) => c.k), include_agents: agents.checked },
      });
      shown.hidden = false;
      shown.replaceChildren(
        el(
          "div",
          { class: "panel flat", style: "margin-top: 12px" },
          el("strong", {}, "Signing secret: copy it now, it won't be shown again."),
          el("pre", { style: "margin: 10px 0" }, el("code", { class: "webhook-secret" }, r.secret)),
          el("button", { class: "btn secondary small", type: "button", onclick: () => copyText(r.secret) }, "Copy secret"),
          " ",
          el("button", { class: "btn small", type: "button", onclick: () => render() }, "Done")
        )
      );
    } catch (e) {
      toast((e as Error).message, "error");
    } finally {
      add.disabled = false;
    }
  });
  return el(
    "section",
    { class: "section" },
    el("h2", {}, "Webhooks"),
    intro,
    list,
    pro
      ? el(
          "div",
          { style: "margin-top: 12px" },
          el("div", { class: "row", style: "flex-wrap: wrap; gap: 8px" }, url, only),
          el("div", { style: "margin-top: 8px" }, ...checks.map((c) => c.label)),
          el("label", { class: "small", style: "display: inline-flex; gap: 6px; align-items: center; margin: 4px 0 10px" }, agents, "Also send changes agents make"),
          el("div", {}, add),
          shown
        )
      : el("p", { class: "muted small" }, "Your plan has ended, so these are paused. ", el("a", { href: "/pro/" }, "Get Pro"), " to send them again.")
  );
}

render().catch((e) => root.replaceChildren(el("p", { class: "error" }, (e as Error).message)));
