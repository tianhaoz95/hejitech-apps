import { dashboardUrl, type Env } from "../env.ts";
import { getProjectInstallationToken, githubRequest } from "./github.ts";

export interface PrVerification {
  state: "pending" | "success" | "failure";
  description: string;
}

export function prVerification(stages: Array<string | null>): PrVerification | null {
  if (stages.length === 0) return null;
  const total = stages.length;
  const verified = stages.filter((s) => s === "verified").length;
  const reopened = stages.filter((s) => s === "reopened").length;
  const noun = total === 1 ? "report" : "reports";
  if (reopened > 0) {
    return { state: "failure", description: `${reopened} of ${total} ${noun} still broken on the preview` };
  }
  if (verified === total) {
    return { state: "success", description: total === 1 ? "Report verified" : `All ${total} reports verified` };
  }
  const shipped = stages.filter((s) => s === "shipped").length;
  return {
    state: "pending",
    description: shipped > 0
      ? `${verified}/${total} ${noun} verified; waiting on the preview check`
      : `${verified}/${total} ${noun} verified; ship a preview build to check it`,
  };
}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Client = any;

export async function syncPrStatus(env: Env, adminClient: Client, projectId: string, prNumber: number): Promise<void> {
  try {
    const { data: project } = await adminClient.from("projects").select("*").eq("id", projectId).maybeSingle();
    if (!project || project.delivery_mode !== "branch" || !project.github_repo) return;

    const { data: items } = await adminClient
      .from("feedback_items")
      .select("id, fix_stage")
      .eq("project_id", projectId)
      .eq("fix_pr_number", prNumber)
      .eq("is_archived", false);
    const verification = prVerification((items ?? []).map((i: { fix_stage: string | null }) => i.fix_stage));
    if (!verification) return;

    const token = await getProjectInstallationToken(env, adminClient, project);
    if (!token) return;
    const prRes = await githubRequest(token, "GET", `/repos/${project.github_repo}/pulls/${prNumber}`);
    if (!prRes.ok) return;
    const pr = (await prRes.json()) as { state?: string; head?: { sha?: string } };
    if (pr.state !== "open" || !pr.head?.sha) return;

    const res = await githubRequest(token, "POST", `/repos/${project.github_repo}/statuses/${pr.head.sha}`, {
      state: verification.state,
      context: "FeedbackKit",
      description: verification.description.slice(0, 140),
      target_url: `${dashboardUrl(env)}/projects/${projectId}`,
    });
    if (!res.ok) {
      console.warn(`FeedbackKit PR status failed (${res.status}):`, await res.text());
    }
  } catch (err) {
    console.warn("syncPrStatus failed:", err);
  }
}
