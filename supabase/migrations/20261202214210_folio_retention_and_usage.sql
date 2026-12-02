SET local check_function_bodies = off;

CREATE TABLE "folio"."monthly_usage" (
  "user_id"      uuid                     NOT NULL,
  "period"       text                     NOT NULL,
  "requests"     bigint                   NOT NULL DEFAULT 0,
  "api_requests" bigint                   NOT NULL DEFAULT 0,
  "mcp_requests" bigint                   NOT NULL DEFAULT 0,
  "updated_at"   timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "monthly_usage_pkey" PRIMARY KEY (user_id, period)
);

ALTER TABLE "folio"."monthly_usage"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "folio"."user_settings" (
  "user_id"       uuid                     NOT NULL,
  "max_artifacts" integer,
  "max_versions"  integer,
  "updated_at"    timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "user_settings_max_artifacts_check" CHECK (((max_artifacts IS NULL) OR (max_artifacts >= 1))),
  CONSTRAINT "user_settings_max_versions_check" CHECK (((max_versions IS NULL) OR (max_versions >= 1))),
  CONSTRAINT "user_settings_pkey" PRIMARY KEY (user_id)
);

ALTER TABLE "folio"."user_settings"
  ENABLE ROW LEVEL SECURITY;

ALTER TABLE "folio"."artifacts"
  ADD COLUMN "max_versions" integer;

CREATE OR REPLACE FUNCTION folio.record_usage (
  p_user   uuid,
  p_period text,
  p_kind   text,
  p_count  integer DEFAULT 1
)
  RETURNS void
  LANGUAGE sql
  SECURITY DEFINER
  SET search_path TO 'folio'
  AS $function$
  insert into monthly_usage (user_id, period, requests, api_requests, mcp_requests, updated_at)
  values (
    p_user,
    p_period,
    p_count,
    case when p_kind = 'api' then p_count else 0 end,
    case when p_kind = 'mcp' then p_count else 0 end,
    now()
  )
  on conflict (user_id, period) do update set
    requests = monthly_usage.requests + p_count,
    api_requests = monthly_usage.api_requests + case when p_kind = 'api' then p_count else 0 end,
    mcp_requests = monthly_usage.mcp_requests + case when p_kind = 'mcp' then p_count else 0 end,
    updated_at = now()
$function$;

CREATE OR REPLACE FUNCTION folio.user_storage_stats (
  p_user uuid
)
  RETURNS TABLE (
    storage_bytes  bigint,
    artifact_count bigint,
    favorite_count bigint,
    version_count  bigint
  )
  LANGUAGE sql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'folio'
  AS $function$
  select
    coalesce((select sum(b.size)::bigint from blobs b join artifacts a on a.id = b.artifact_id where a.owner_id = p_user), 0)
      + coalesce((select sum(d.bytes)::bigint from artifact_data d join artifacts a on a.id = d.artifact_id where a.owner_id = p_user), 0),
    (select count(*)::bigint from artifacts a where a.owner_id = p_user),
    (select count(*)::bigint from favorites f join artifacts a on a.id = f.artifact_id where f.user_id = p_user and a.owner_id = p_user),
    (select count(*)::bigint from versions v join artifacts a on a.id = v.artifact_id where a.owner_id = p_user)
$function$;

ALTER TABLE "folio"."artifacts"
  ADD CONSTRAINT "artifacts_max_versions_check" CHECK (((max_versions IS NULL) OR (max_versions >= 1)));

ALTER TABLE "folio"."monthly_usage"
  ADD CONSTRAINT "monthly_usage_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "folio"."user_settings"
  ADD CONSTRAINT "user_settings_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

REVOKE ALL ON FUNCTION "folio"."record_usage"(uuid, text, text, integer) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "folio"."record_usage"(uuid, text, text, integer) TO "service_role";

REVOKE ALL ON FUNCTION "folio"."user_storage_stats"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "folio"."user_storage_stats"(uuid) TO "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "folio"."monthly_usage" TO "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "folio"."user_settings" TO "service_role";
