SET local check_function_bodies = off;

DROP FUNCTION "folio"."record_usage"(uuid, text, text, integer);

ALTER TABLE "folio"."monthly_usage"
  ADD COLUMN "saves" bigint NOT NULL DEFAULT 0;

CREATE OR REPLACE FUNCTION folio.commit_version (
  p_artifact      uuid,
  p_base          integer,
  p_manifest      jsonb,
  p_message       text,
  p_author        uuid,
  p_agent         text,
  p_model         text,
  p_via           text,
  p_kind          text,
  p_suggestion    uuid    DEFAULT NULL::uuid,
  p_restored_from integer DEFAULT NULL::integer
)
  RETURNS integer
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'folio'
  AS $function$
declare
  v_head integer;
  v_next integer;
  v_owner uuid;
begin
  select head_version into v_head from artifacts where id = p_artifact for update;
  if not found then
    raise exception 'not_found';
  end if;
  if v_head <> p_base then
    raise exception 'stale:%', v_head;
  end if;
  v_next := v_head + 1;
  insert into versions (artifact_id, number, parent, manifest, message, author_id, agent, model, via, kind, suggestion_id, restored_from)
  values (p_artifact, v_next, nullif(v_head, 0), p_manifest, coalesce(p_message, ''), p_author, p_agent, p_model, p_via, p_kind, p_suggestion, p_restored_from);
  update artifacts set head_version = v_next, updated_at = now() where id = p_artifact returning owner_id into v_owner;
  insert into monthly_usage (user_id, period, saves) values (v_owner, to_char(now() at time zone 'UTC', 'YYYY-MM'), 1)
  on conflict (user_id, period) do update set saves = monthly_usage.saves + 1, updated_at = now();
  return v_next;
end;
$function$;

CREATE OR REPLACE FUNCTION folio.owner_usage (
  p_user   uuid,
  p_period text
)
  RETURNS TABLE (
    saves         bigint,
    storage_bytes bigint
  )
  LANGUAGE sql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'folio'
  AS $function$
  select
    coalesce((select u.saves from monthly_usage u where u.user_id = p_user and u.period = p_period), 0),
    (select s.storage_bytes from user_storage_stats(p_user) s)
$function$;

CREATE OR REPLACE FUNCTION folio.record_usage (
  p_user   uuid,
  p_period text,
  p_kind   text,
  p_count  integer DEFAULT 1
)
  RETURNS bigint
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
  returning requests
$function$;

REVOKE ALL ON FUNCTION "folio"."owner_usage"(uuid, text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "folio"."owner_usage"(uuid, text) TO "service_role";

REVOKE ALL ON FUNCTION "folio"."record_usage"(uuid, text, text, integer) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "folio"."record_usage"(uuid, text, text, integer) TO "service_role";
