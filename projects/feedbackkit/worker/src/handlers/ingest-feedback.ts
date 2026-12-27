import { createAdminClient, SCREENSHOT_BUCKET, type Env } from "../env.ts";
import { decodeBase64 } from "../_shared/encoding.ts";
import { corsHeaders, json } from "../_shared/http.ts";
import { isOriginAllowed } from "../_shared/origin.ts";
import { sanitizeReporter, sanitizeReporterId } from "../_shared/reporter.ts";

interface IngestProduct {
  key: string;
  name?: string;
  description?: string;
  is_default?: boolean;
}

interface IngestPayload {
  project_key: string;
  id: string;
  created_at: string;
  text: string;
  screenshot_raw_png_base64?: string;
  screenshot_annotated_png_base64?: string;
  annotations: unknown;
  environment: Record<string, unknown>;
  attachment_filename?: string;
  attachment_mime_type?: string;
  attachment_data_base64?: string;
  product_keys?: string[];
  products?: IngestProduct[];
  logs?: unknown;
  reporter_id?: string;
  reporter?: unknown;
  notify_reporter?: boolean;
}

interface IngestLogEntry {
  level: string;
  message: string;
  timestamp: string;
}

const MAX_LOG_ENTRIES = 100;
const MAX_LOG_MESSAGE_LENGTH = 2000;

export async function handleIngestFeedback(req: Request, env: Env): Promise<Response> {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  const rateLimitPerMinute = Number(env.INGEST_RATE_LIMIT_PER_MINUTE ?? "30");
  const supabase = createAdminClient(env);

  if (req.method === "GET") {
    const url = new URL(req.url);
    const projectKey = url.searchParams.get("project_key") || req.headers.get("x-project-key");

    if (!projectKey) {
      return json({ error: "missing project_key parameter" }, 400);
    }

    const { data: project, error: projectError } = await supabase
      .from("projects")
      .select("id")
      .eq("project_key", projectKey)
      .single();

    if (projectError || !project) {
      return json({ error: "unknown project_key" }, 401);
    }

    const { data: products, error: productsError } = await supabase
      .from("products")
      .select("id, key, name, description, is_default, created_at")
      .eq("project_id", project.id)
      .order("created_at", { ascending: true });

    if (productsError) {
      return json({ error: "failed to fetch products", detail: productsError.message }, 500);
    }

    return json({ products: products ?? [] }, 200);
  }

  if (req.method !== "POST") {
    return json({ error: "method not allowed" }, 405);
  }

  let payload: IngestPayload;
  try {
    payload = (await req.json()) as IngestPayload;
  } catch {
    return json({ error: "invalid JSON body" }, 400);
  }

  if (!payload.project_key || !payload.id || payload.text === undefined) {
    return json({ error: "missing required fields" }, 400);
  }

  const { data: project, error: projectError } = await supabase
    .from("projects")
    .select("*")
    .eq("project_key", payload.project_key)
    .single();

  if (projectError || !project) {
    return json({ error: "unknown project_key" }, 401);
  }

  const origin = req.headers.get("origin");
  if (!isOriginAllowed(origin, project.allowed_origins)) {
    return json({ error: "origin_not_allowed", origin }, 403);
  }

  if (rateLimitPerMinute > 0) {
    const since = new Date(Date.now() - 60_000).toISOString();
    const { count, error: countError } = await supabase
      .from("feedback_items")
      .select("id", { count: "exact", head: true })
      .eq("project_id", project.id)
      .gte("received_at", since);
    if (!countError && (count ?? 0) >= rateLimitPerMinute) {
      return json({ error: "rate_limited" }, 429);
    }
  }

  const { data: admission, error: admissionError } = await supabase.rpc("report_admission", { p_project_id: project.id });
  const locked = !admissionError && admission?.locked === true;
  const storeMedia = !!admissionError || admission?.store_media !== false;

  let resolvedProducts: IngestProduct[] = [];
  let resolvedProductKeys: string[] = [];

  if (payload.product_keys && payload.product_keys.length > 0) {
    resolvedProductKeys = Array.from(new Set(payload.product_keys));
    const { data: dbProducts } = await supabase
      .from("products")
      .select("key, name, description, is_default")
      .eq("project_id", project.id)
      .in("key", resolvedProductKeys);

    const dbMap = new Map((dbProducts ?? []).map((p: IngestProduct) => [p.key, p]));
    resolvedProducts = resolvedProductKeys.map((key) => {
      const match = dbMap.get(key);
      const passedProduct = payload.products?.find((p) => p.key === key);
      return {
        key,
        name: match?.name ?? passedProduct?.name ?? key,
        description: match?.description ?? passedProduct?.description ?? "",
        is_default: match?.is_default ?? passedProduct?.is_default ?? false,
      };
    });
  } else if (payload.products && payload.products.length > 0) {
    resolvedProducts = payload.products;
    resolvedProductKeys = payload.products.map((p) => p.key);
  }

  let rawPath: string | null = null;
  let annotatedPath: string | null = null;
  if (storeMedia && payload.screenshot_raw_png_base64 && payload.screenshot_annotated_png_base64) {
    rawPath = `${project.id}/${payload.id}/raw.png`;
    annotatedPath = `${project.id}/${payload.id}/annotated.png`;

    const [rawUpload, annotatedUpload] = await Promise.all([
      supabase.storage
        .from(SCREENSHOT_BUCKET)
        .upload(rawPath, decodeBase64(payload.screenshot_raw_png_base64), {
          contentType: "image/png",
          upsert: true,
        }),
      supabase.storage
        .from(SCREENSHOT_BUCKET)
        .upload(annotatedPath, decodeBase64(payload.screenshot_annotated_png_base64), {
          contentType: "image/png",
          upsert: true,
        }),
    ]);

    if (rawUpload.error || annotatedUpload.error) {
      return json(
        { error: "failed to store screenshots", detail: rawUpload.error ?? annotatedUpload.error },
        500,
      );
    }
  }

  let attachmentPath: string | null = null;
  if (storeMedia && payload.attachment_data_base64 && payload.attachment_filename) {
    attachmentPath = `${project.id}/${payload.id}/attachment/${sanitizeFilename(payload.attachment_filename)}`;
    const { error: attachmentError } = await supabase.storage
      .from(SCREENSHOT_BUCKET)
      .upload(attachmentPath, decodeBase64(payload.attachment_data_base64), {
        contentType: payload.attachment_mime_type || "application/octet-stream",
        upsert: true,
      });
    if (attachmentError) {
      return json({ error: "failed to store attachment", detail: attachmentError }, 500);
    }
  }

  const logs = sanitizeLogs(payload.logs);
  const reporterId = sanitizeReporterId(payload.reporter_id);
  const reporter = sanitizeReporter(payload.reporter);

  const row = {
    id: payload.id,
    project_id: project.id,
    text: payload.text,
    screenshot_raw_path: rawPath,
    screenshot_annotated_path: annotatedPath,
    annotations: payload.annotations ?? [],
    environment: payload.environment ?? {},
    created_at: payload.created_at ?? new Date().toISOString(),
    attachment_path: attachmentPath,
    attachment_filename: attachmentPath ? payload.attachment_filename : null,
    attachment_mime_type: attachmentPath ? (payload.attachment_mime_type ?? null) : null,
    products: resolvedProducts,
    product_keys: resolvedProductKeys,
    ...(logs.length > 0 ? { logs } : {}),
    ...(reporterId ? { reporter_id: reporterId } : {}),
    ...(reporter ? { reporter } : {}),
    ...(typeof payload.notify_reporter === "boolean" ? { notify_reporter: payload.notify_reporter } : {}),
    ...(locked ? { locked: true } : {}),
  };
  let { error: insertError } = await supabase.from("feedback_items").insert(row);
  if (insertError && /notify_reporter|locked/.test(insertError.message)) {
    const { notify_reporter: _unused, locked: _locked, ...withoutNewColumns } = row as Record<string, unknown>;
    ({ error: insertError } = await supabase.from("feedback_items").insert(withoutNewColumns));
  }

  if (insertError) {
    return json({ error: "failed to record feedback", detail: insertError.message }, 500);
  }

  return json({ id: payload.id }, 201);
}

function sanitizeLogs(raw: unknown): IngestLogEntry[] {
  if (!Array.isArray(raw)) return [];
  return raw
    .filter((entry): entry is Record<string, unknown> => !!entry && typeof entry === "object")
    .slice(-MAX_LOG_ENTRIES)
    .map((entry) => ({
      level: typeof entry.level === "string" ? entry.level.slice(0, 16) : "log",
      message: String(entry.message ?? "").slice(0, MAX_LOG_MESSAGE_LENGTH),
      timestamp: typeof entry.timestamp === "string" ? entry.timestamp.slice(0, 40) : new Date().toISOString(),
    }));
}

function sanitizeFilename(filename: string): string {
  const base = filename.split(/[/\\]/).pop() || "attachment";
  return base.replace(/[^a-zA-Z0-9._-]/g, "_").slice(-200);
}
