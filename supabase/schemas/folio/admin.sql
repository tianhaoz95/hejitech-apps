-- Folio admin access and business-intelligence analytics (service_role only).
--
-- Who may open /admin/ (projects/folio/scripts/make_admin.sh). Keyed by auth.users.id so admin
-- privilege is bound to the immutable account id and cannot be granted or revoked from the web.
-- Only the Worker (service_role) and the manual CLI read or write this table.
create table folio.admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  note text,
  granted_at timestamptz not null default now()
);
alter table folio.admins enable row level security;
grant select, insert, update, delete on table folio.admins to service_role;

-- ---------------------------------------------------------------- admin analytics RPCs (service_role)
--
-- `auth.users` is shared across every HEJI product (supabase/README.md). Every query below defines
-- "Folio users" strictly as user_ids that have created or touched at least one row in the `folio`
-- schema, so users of other HEJI apps are never counted here.

create or replace function folio.admin_overview(p_days integer default 30)
returns jsonb
language plpgsql
stable
security definer
set search_path = folio, pg_catalog
as $$
declare
  v_days integer := greatest(7, least(coalesce(p_days, 30), 180));
  v_now timestamptz := now();
  v_cur_period text := to_char(v_now at time zone 'UTC', 'YYYY-MM');
  v_prev_period text := to_char((date_trunc('month', v_now at time zone 'UTC') - interval '1 month'), 'YYYY-MM');
  v_result jsonb;
begin
  with folio_touches as (
    select owner_id as user_id, created_at as first_at, updated_at as last_at from folio.artifacts
    union all
    select user_id, created_at, created_at from folio.members
    union all
    select author_id, created_at, created_at from folio.versions where author_id is not null
    union all
    select author_id, created_at, updated_at from folio.suggestions where author_id is not null
    union all
    select author_id, created_at, created_at from folio.comments where author_id is not null
    union all
    select actor_id, created_at, created_at from folio.events where actor_id is not null
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from folio.access_tokens
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from folio.push_devices
    union all
    select user_id, created_at, created_at from folio.favorites
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from folio.webhooks
    union all
    select user_id, updated_at, updated_at from folio.user_settings
    union all
    select user_id, updated_at, updated_at from folio.monthly_usage
    union all
    select user_id, signed_at, updated_at from folio.purchases
    union all
    select user_id, created_at, created_at from folio.billing_customers
    union all
    select user_id, granted_at, granted_at from folio.admins
  ),
  folio_users as (
    select
      user_id,
      min(first_at) as first_seen_at,
      max(last_at) as last_active_at
    from folio_touches
    where user_id is not null
    group by user_id
  ),
  active_prod_purchases as (
    select distinct on (user_id)
      user_id, source, tier, expires_at
    from folio.purchases
    where environment = 'production'
      and revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id,
      case when tier = 'lifetime' then 2 else 1 end desc,
      expires_at desc nulls last
  ),
  active_sandbox_purchases as (
    select distinct user_id
    from folio.purchases
    where environment <> 'production'
      and revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
  ),
  ever_prod_buyers as (
    select distinct user_id
    from folio.purchases
    where environment = 'production'
  ),
  month_slots as (
    select to_char((date_trunc('month', v_now at time zone 'UTC') - (n || ' months')::interval), 'YYYY-MM') as period
    from generate_series(5, 0, -1) as n
  ),
  monthly_agg as (
    select
      m.period,
      coalesce(sum(u.requests), 0)::bigint as requests,
      coalesce(sum(u.api_requests), 0)::bigint as api_requests,
      coalesce(sum(u.mcp_requests), 0)::bigint as mcp_requests,
      count(distinct u.user_id) filter (where u.requests > 0)::bigint as active_users
    from month_slots m
    left join folio.monthly_usage u on u.period = m.period
    group by m.period
    order by m.period
  ),
  day_slots as (
    select ((v_now at time zone 'UTC')::date - n) as d
    from generate_series(v_days - 1, 0, -1) as n
  ),
  daily_active as (
    select d, count(distinct user_id)::bigint as active_users
    from (
      select (created_at at time zone 'UTC')::date as d, actor_id as user_id
      from folio.events
      where actor_id is not null and created_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (created_at at time zone 'UTC')::date as d, author_id as user_id
      from folio.versions
      where author_id is not null and created_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (updated_at at time zone 'UTC')::date as d, user_id
      from folio.monthly_usage
      where requests > 0 and updated_at >= (v_now - make_interval(days => v_days + 1))
    ) s
    group by d
  ),
  daily_new_users as (
    select (first_seen_at at time zone 'UTC')::date as d, count(*)::bigint as new_users
    from folio_users
    where first_seen_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_artifacts as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as artifacts
    from folio.artifacts
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_versions as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as versions
    from folio.versions
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_events as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as events
    from folio.events
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_comments as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as comments
    from folio.comments
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_suggestions as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as suggestions
    from folio.suggestions
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_series as (
    select
      to_char(s.d, 'YYYY-MM-DD') as date,
      coalesce(da.active_users, 0) as active_users,
      coalesce(dn.new_users, 0) as new_users,
      coalesce(dart.artifacts, 0) as artifacts,
      coalesce(dv.versions, 0) as versions,
      coalesce(de.events, 0) as events,
      coalesce(dc.comments, 0) as comments,
      coalesce(ds.suggestions, 0) as suggestions
    from day_slots s
    left join daily_active da on da.d = s.d
    left join daily_new_users dn on dn.d = s.d
    left join daily_artifacts dart on dart.d = s.d
    left join daily_versions dv on dv.d = s.d
    left join daily_events de on de.d = s.d
    left join daily_comments dc on dc.d = s.d
    left join daily_suggestions ds on ds.d = s.d
    order by s.d
  ),
  top_agents as (
    select
      e.agent,
      e.via,
      count(*) filter (where e.created_at >= v_now - make_interval(days => v_days))::bigint as events_window,
      count(*)::bigint as events_total,
      count(distinct e.actor_id)::bigint as unique_users
    from folio.events e
    group by e.agent, e.via
    order by events_window desc, events_total desc
    limit 14
  ),
  via_mix as (
    select
      e.via,
      count(*) filter (where e.created_at >= v_now - make_interval(days => v_days))::bigint as events_window,
      count(*)::bigint as events_total
    from folio.events e
    group by e.via
    order by events_total desc
  ),
  artifact_storage as (
    select
      a.id,
      a.slug,
      a.title,
      a.owner_id,
      a.visibility,
      a.head_version,
      a.updated_at,
      coalesce((select sum(b.size)::bigint from folio.blobs b where b.artifact_id = a.id), 0)
        + coalesce((select d.bytes::bigint from folio.artifact_data d where d.artifact_id = a.id), 0) as storage_bytes
    from folio.artifacts a
  ),
  top_artifacts as (
    select
      s.slug,
      s.title,
      s.owner_id,
      u.email as owner_email,
      s.visibility,
      s.head_version,
      s.storage_bytes,
      s.updated_at
    from artifact_storage s
    left join auth.users u on u.id = s.owner_id
    order by s.storage_bytes desc, s.head_version desc
    limit 10
  ),
  failing_webhooks as (
    select
      w.id,
      w.user_id,
      u.email,
      w.url,
      w.failures,
      w.last_status,
      w.last_error,
      w.last_sent_at
    from folio.webhooks w
    left join auth.users u on u.id = w.user_id
    where w.failures > 0 or w.last_error is not null
    order by w.failures desc, w.last_sent_at desc nulls last
    limit 20
  ),
  recent_billing as (
    select
      be.id,
      be.type,
      be.user_id,
      u.email,
      be.received_at
    from folio.billing_events be
    left join auth.users u on u.id = be.user_id
    order by be.received_at desc
    limit 20
  ),
  grants_list as (
    select
      pg.email,
      pg.until,
      pg.note,
      pg.granted_at,
      (pg.until is null or pg.until > v_now) as active
    from folio.pro_grants pg
    order by pg.granted_at desc
  ),
  mcp_users as (
    select distinct user_id from folio.monthly_usage where mcp_requests > 0
    union
    select distinct user_id from folio.access_tokens
    union
    select distinct actor_id from folio.events where via = 'mcp' and actor_id is not null
  ),
  collab_users as (
    select distinct owner_id as user_id from folio.artifacts where visibility = 'link'
    union
    select distinct a.owner_id from folio.members m join folio.artifacts a on a.id = m.artifact_id
    union
    select distinct user_id from folio.members
    union
    select distinct author_id from folio.comments where author_id is not null
    union
    select distinct author_id from folio.suggestions where author_id is not null
  )
  select jsonb_build_object(
    'generated_at', v_now,
    'window_days', v_days,
    'current_period', v_cur_period,
    'users', jsonb_build_object(
      'total', (select count(*)::bigint from folio_users),
      'dau', (select count(*)::bigint from folio_users where last_active_at >= v_now - interval '24 hours'),
      'wau', (select count(*)::bigint from folio_users where last_active_at >= v_now - interval '7 days'),
      'mau', (select count(*)::bigint from folio_users where last_active_at >= v_now - interval '30 days'),
      'new_7d', (select count(*)::bigint from folio_users where first_seen_at >= v_now - interval '7 days'),
      'new_prev_7d', (select count(*)::bigint from folio_users where first_seen_at >= v_now - interval '14 days' and first_seen_at < v_now - interval '7 days'),
      'new_30d', (select count(*)::bigint from folio_users where first_seen_at >= v_now - interval '30 days'),
      'new_prev_30d', (select count(*)::bigint from folio_users where first_seen_at >= v_now - interval '60 days' and first_seen_at < v_now - interval '30 days'),
      'admins', (select count(*)::bigint from folio.admins)
    ),
    'monetization', jsonb_build_object(
      'paying_pro', (select count(*)::bigint from active_prod_purchases),
      'stripe_annual', (select count(*)::bigint from active_prod_purchases where source = 'stripe' and tier = 'annual'),
      'stripe_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'stripe' and tier = 'lifetime'),
      'app_store_annual', (select count(*)::bigint from active_prod_purchases where source = 'app_store' and tier = 'annual'),
      'app_store_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'app_store' and tier = 'lifetime'),
      'active_grants', (select count(*)::bigint from folio.pro_grants where until is null or until > v_now),
      'lapsed_paid', (select count(*)::bigint from ever_prod_buyers b where not exists (select 1 from active_prod_purchases a where a.user_id = b.user_id)),
      'sandbox_active', (select count(*)::bigint from active_sandbox_purchases),
      'billing_customers', (select count(*)::bigint from folio.billing_customers)
    ),
    'usage', jsonb_build_object(
      'current_month', coalesce(
        (select jsonb_build_object('period', period, 'requests', requests, 'api_requests', api_requests, 'mcp_requests', mcp_requests, 'active_users', active_users)
         from monthly_agg where period = v_cur_period),
        jsonb_build_object('period', v_cur_period, 'requests', 0, 'api_requests', 0, 'mcp_requests', 0, 'active_users', 0)
      ),
      'prev_month', coalesce(
        (select jsonb_build_object('period', period, 'requests', requests, 'api_requests', api_requests, 'mcp_requests', mcp_requests, 'active_users', active_users)
         from monthly_agg where period = v_prev_period),
        jsonb_build_object('period', v_prev_period, 'requests', 0, 'api_requests', 0, 'mcp_requests', 0, 'active_users', 0)
      ),
      'all_time_requests', coalesce((select sum(requests)::bigint from folio.monthly_usage), 0),
      'all_time_api_requests', coalesce((select sum(api_requests)::bigint from folio.monthly_usage), 0),
      'all_time_mcp_requests', coalesce((select sum(mcp_requests)::bigint from folio.monthly_usage), 0),
      'monthly_series', coalesce((select jsonb_agg(to_jsonb(m) order by m.period) from monthly_agg m), '[]'::jsonb)
    ),
    'storage', jsonb_build_object(
      'total_bytes', coalesce((select sum(size)::bigint from folio.blobs), 0) + coalesce((select sum(bytes)::bigint from folio.artifact_data), 0),
      'text_bytes', coalesce((select sum(size)::bigint from folio.blobs where not in_storage), 0),
      'binary_bytes', coalesce((select sum(size)::bigint from folio.blobs where in_storage), 0),
      'live_data_bytes', coalesce((select sum(bytes)::bigint from folio.artifact_data), 0),
      'blob_count', (select count(*)::bigint from folio.blobs),
      'binary_blob_count', (select count(*)::bigint from folio.blobs where in_storage),
      'live_data_artifacts', (select count(*)::bigint from folio.artifact_data)
    ),
    'content', jsonb_build_object(
      'artifacts_total', (select count(*)::bigint from folio.artifacts),
      'artifacts_link', (select count(*)::bigint from folio.artifacts where visibility = 'link'),
      'artifacts_private', (select count(*)::bigint from folio.artifacts where visibility = 'private'),
      'artifacts_forked', (select count(*)::bigint from folio.artifacts where forked_from is not null),
      'artifacts_with_tags', (select count(*)::bigint from folio.artifacts where coalesce(array_length(tags, 1), 0) > 0),
      'versions_total', (select count(*)::bigint from folio.versions),
      'versions_window', (select count(*)::bigint from folio.versions where created_at >= v_now - make_interval(days => v_days)),
      'suggestions_total', (select count(*)::bigint from folio.suggestions),
      'suggestions_open', (select count(*)::bigint from folio.suggestions where status = 'open'),
      'suggestions_accepted', (select count(*)::bigint from folio.suggestions where status = 'accepted'),
      'suggestions_rejected', (select count(*)::bigint from folio.suggestions where status = 'rejected'),
      'suggestions_withdrawn', (select count(*)::bigint from folio.suggestions where status = 'withdrawn'),
      'comments_total', (select count(*)::bigint from folio.comments),
      'comments_resolved', (select count(*)::bigint from folio.comments where resolved),
      'comments_unresolved', (select count(*)::bigint from folio.comments where not resolved),
      'events_total', (select count(*)::bigint from folio.events),
      'events_window', (select count(*)::bigint from folio.events where created_at >= v_now - make_interval(days => v_days)),
      'favorites_total', (select count(*)::bigint from folio.favorites)
    ),
    'collaboration', jsonb_build_object(
      'shared_artifacts', (select count(distinct artifact_id)::bigint from folio.members),
      'memberships_total', (select count(*)::bigint from folio.members),
      'invites_total', (select count(*)::bigint from folio.invites),
      'invites_active', (select count(*)::bigint from folio.invites where not revoked and (expires_at is null or expires_at > v_now)),
      'invite_uses_total', coalesce((select sum(uses)::bigint from folio.invites), 0)
    ),
    'surfaces', jsonb_build_object(
      'users_with_tokens', (select count(distinct user_id)::bigint from folio.access_tokens),
      'tokens_total', (select count(*)::bigint from folio.access_tokens),
      'tokens_active_30d', (select count(*)::bigint from folio.access_tokens where last_used_at >= v_now - interval '30 days'),
      'users_with_push', (select count(distinct user_id)::bigint from folio.push_devices),
      'push_devices_prod', (select count(*)::bigint from folio.push_devices where environment = 'production'),
      'push_devices_sandbox', (select count(*)::bigint from folio.push_devices where environment = 'sandbox'),
      'users_with_webhooks', (select count(distinct user_id)::bigint from folio.webhooks),
      'webhooks_total', (select count(*)::bigint from folio.webhooks),
      'webhooks_failing', (select count(*)::bigint from folio.webhooks where failures > 0),
      'webhooks_paused', (select count(*)::bigint from folio.webhooks where failures >= 25)
    ),
    'funnel', jsonb_build_object(
      'total_users', (select count(*)::bigint from folio_users),
      'created_artifact', (select count(distinct owner_id)::bigint from folio.artifacts),
      'used_mcp', (select count(*)::bigint from mcp_users),
      'collaborated', (select count(*)::bigint from collab_users),
      'paying_pro', (select count(*)::bigint from active_prod_purchases)
    ),
    'daily_series', coalesce((select jsonb_agg(to_jsonb(d) order by d.date) from daily_series d), '[]'::jsonb),
    'top_agents', coalesce((select jsonb_agg(to_jsonb(a)) from top_agents a), '[]'::jsonb),
    'via_mix', coalesce((select jsonb_agg(to_jsonb(v)) from via_mix v), '[]'::jsonb),
    'top_artifacts', coalesce((select jsonb_agg(to_jsonb(t)) from top_artifacts t), '[]'::jsonb),
    'failing_webhooks', coalesce((select jsonb_agg(to_jsonb(w)) from failing_webhooks w), '[]'::jsonb),
    'recent_billing_events', coalesce((select jsonb_agg(to_jsonb(b)) from recent_billing b), '[]'::jsonb),
    'pro_grants', coalesce((select jsonb_agg(to_jsonb(g)) from grants_list g), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function folio.admin_overview(integer) from public, anon, authenticated;
grant execute on function folio.admin_overview(integer) to service_role;

-- Returns per-user metrics for every Folio user (ordered by current-month requests, then last active).
create or replace function folio.admin_users(p_limit integer default 500)
returns jsonb
language plpgsql
stable
security definer
set search_path = folio, pg_catalog
as $$
declare
  v_limit integer := greatest(1, least(coalesce(p_limit, 500), 2000));
  v_now timestamptz := now();
  v_cur_period text := to_char(v_now at time zone 'UTC', 'YYYY-MM');
  v_result jsonb;
begin
  with folio_touches as (
    select owner_id as user_id, created_at as first_at, updated_at as last_at from folio.artifacts
    union all
    select user_id, created_at, created_at from folio.members
    union all
    select author_id, created_at, created_at from folio.versions where author_id is not null
    union all
    select author_id, created_at, updated_at from folio.suggestions where author_id is not null
    union all
    select author_id, created_at, created_at from folio.comments where author_id is not null
    union all
    select actor_id, created_at, created_at from folio.events where actor_id is not null
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from folio.access_tokens
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from folio.push_devices
    union all
    select user_id, created_at, created_at from folio.favorites
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from folio.webhooks
    union all
    select user_id, updated_at, updated_at from folio.user_settings
    union all
    select user_id, updated_at, updated_at from folio.monthly_usage
    union all
    select user_id, signed_at, updated_at from folio.purchases
    union all
    select user_id, created_at, created_at from folio.billing_customers
    union all
    select user_id, granted_at, granted_at from folio.admins
  ),
  folio_users as (
    select
      user_id,
      min(first_at) as first_seen_at,
      max(last_at) as last_active_at
    from folio_touches
    where user_id is not null
    group by user_id
  ),
  owned_stats as (
    select
      a.owner_id as user_id,
      count(*)::bigint as artifacts_owned,
      count(*) filter (where a.visibility = 'link')::bigint as artifacts_link
    from folio.artifacts a
    group by a.owner_id
  ),
  blob_stats as (
    select
      a.owner_id as user_id,
      coalesce(sum(b.size), 0)::bigint as blob_bytes
    from folio.blobs b
    join folio.artifacts a on a.id = b.artifact_id
    group by a.owner_id
  ),
  data_stats as (
    select
      a.owner_id as user_id,
      coalesce(sum(d.bytes), 0)::bigint as data_bytes
    from folio.artifact_data d
    join folio.artifacts a on a.id = d.artifact_id
    group by a.owner_id
  ),
  version_stats as (
    select
      a.owner_id as user_id,
      count(*)::bigint as versions
    from folio.versions v
    join folio.artifacts a on a.id = v.artifact_id
    group by a.owner_id
  ),
  member_stats as (
    select user_id, count(*)::bigint as artifacts_shared_in
    from folio.members
    group by user_id
  ),
  fav_stats as (
    select user_id, count(*)::bigint as favorites
    from folio.favorites
    group by user_id
  ),
  cur_usage as (
    select user_id, requests, api_requests, mcp_requests
    from folio.monthly_usage
    where period = v_cur_period
  ),
  total_usage as (
    select
      user_id,
      coalesce(sum(requests), 0)::bigint as requests_total,
      coalesce(sum(api_requests), 0)::bigint as api_requests_total,
      coalesce(sum(mcp_requests), 0)::bigint as mcp_requests_total
    from folio.monthly_usage
    group by user_id
  ),
  event_stats as (
    select
      actor_id as user_id,
      count(*) filter (where created_at >= v_now - interval '30 days')::bigint as events_30d,
      count(*)::bigint as events_total
    from folio.events
    where actor_id is not null
    group by actor_id
  ),
  top_user_agent as (
    select distinct on (actor_id)
      actor_id as user_id,
      agent as top_agent
    from (
      select actor_id, agent, count(*) as cnt
      from folio.events
      where actor_id is not null
      group by actor_id, agent
    ) x
    order by actor_id, cnt desc, agent asc
  ),
  comment_stats as (
    select author_id as user_id, count(*)::bigint as comments_total
    from folio.comments
    where author_id is not null
    group by author_id
  ),
  suggestion_stats as (
    select author_id as user_id, count(*)::bigint as suggestions_total
    from folio.suggestions
    where author_id is not null
    group by author_id
  ),
  token_stats as (
    select user_id, count(*)::bigint as tokens_count
    from folio.access_tokens
    group by user_id
  ),
  push_stats as (
    select user_id, count(*)::bigint as push_devices_count
    from folio.push_devices
    group by user_id
  ),
  webhook_stats as (
    select
      user_id,
      count(*)::bigint as webhooks_count,
      count(*) filter (where failures > 0)::bigint as webhooks_failing
    from folio.webhooks
    group by user_id
  ),
  best_purchase as (
    select distinct on (user_id)
      user_id, source, tier, environment, expires_at
    from folio.purchases
    where revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id,
      case when environment = 'production' then 2 else 1 end desc,
      case when tier = 'lifetime' then 2 else 1 end desc,
      expires_at desc nulls last
  ),
  ever_purchase as (
    select distinct user_id from folio.purchases
  ),
  rows as (
    select
      fu.user_id,
      u.email,
      coalesce(u.raw_app_meta_data->>'provider', 'unknown') as provider,
      u.created_at as auth_created_at,
      u.last_sign_in_at,
      fu.first_seen_at,
      fu.last_active_at,
      (adm.user_id is not null) as is_admin,
      jsonb_build_object(
        'pro', (bp.user_id is not null or (pg.email is not null and (pg.until is null or pg.until > v_now))),
        'source', case
          when bp.user_id is not null then bp.source
          when pg.email is not null and (pg.until is null or pg.until > v_now) then 'grant'
          else null
        end,
        'tier', case
          when bp.user_id is not null then bp.tier
          when pg.email is not null and (pg.until is null or pg.until > v_now) then (case when pg.until is not null then 'annual' else 'lifetime' end)
          else null
        end,
        'environment', bp.environment,
        'until', case
          when bp.user_id is not null then (case when bp.tier = 'lifetime' then null else bp.expires_at end)
          when pg.email is not null and (pg.until is null or pg.until > v_now) then pg.until
          else null
        end,
        'had_purchase', (ep.user_id is not null),
        'grant_note', case when pg.email is not null and (pg.until is null or pg.until > v_now) then pg.note else null end
      ) as plan,
      coalesce(os.artifacts_owned, 0) as artifacts_owned,
      coalesce(os.artifacts_link, 0) as artifacts_link,
      coalesce(ms.artifacts_shared_in, 0) as artifacts_shared_in,
      coalesce(fs.favorites, 0) as favorites,
      coalesce(vs.versions, 0) as versions,
      coalesce(bs.blob_bytes, 0) + coalesce(ds.data_bytes, 0) as storage_bytes,
      coalesce(ds.data_bytes, 0) as live_data_bytes,
      coalesce(cu.requests, 0) as requests_month,
      coalesce(cu.api_requests, 0) as api_requests_month,
      coalesce(cu.mcp_requests, 0) as mcp_requests_month,
      coalesce(tu.requests_total, 0) as requests_total,
      coalesce(tu.api_requests_total, 0) as api_requests_total,
      coalesce(tu.mcp_requests_total, 0) as mcp_requests_total,
      coalesce(es.events_30d, 0) as events_30d,
      coalesce(es.events_total, 0) as events_total,
      coalesce(cs.comments_total, 0) as comments_total,
      coalesce(ss.suggestions_total, 0) as suggestions_total,
      coalesce(ts.tokens_count, 0) as tokens_count,
      coalesce(ps.push_devices_count, 0) as push_devices_count,
      coalesce(ws.webhooks_count, 0) as webhooks_count,
      coalesce(ws.webhooks_failing, 0) as webhooks_failing,
      tua.top_agent
    from folio_users fu
    left join auth.users u on u.id = fu.user_id
    left join folio.admins adm on adm.user_id = fu.user_id
    left join owned_stats os on os.user_id = fu.user_id
    left join blob_stats bs on bs.user_id = fu.user_id
    left join data_stats ds on ds.user_id = fu.user_id
    left join version_stats vs on vs.user_id = fu.user_id
    left join member_stats ms on ms.user_id = fu.user_id
    left join fav_stats fs on fs.user_id = fu.user_id
    left join cur_usage cu on cu.user_id = fu.user_id
    left join total_usage tu on tu.user_id = fu.user_id
    left join event_stats es on es.user_id = fu.user_id
    left join top_user_agent tua on tua.user_id = fu.user_id
    left join comment_stats cs on cs.user_id = fu.user_id
    left join suggestion_stats ss on ss.user_id = fu.user_id
    left join token_stats ts on ts.user_id = fu.user_id
    left join push_stats ps on ps.user_id = fu.user_id
    left join webhook_stats ws on ws.user_id = fu.user_id
    left join best_purchase bp on bp.user_id = fu.user_id
    left join ever_purchase ep on ep.user_id = fu.user_id
    left join folio.pro_grants pg on u.email is not null and pg.email = lower(u.email)
    order by coalesce(cu.requests, 0) desc, fu.last_active_at desc
    limit v_limit
  )
  select jsonb_build_object(
    'period', v_cur_period,
    'total', (select count(*)::bigint from folio_users),
    'users', coalesce((select jsonb_agg(to_jsonb(r)) from rows r), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function folio.admin_users(integer) from public, anon, authenticated;
grant execute on function folio.admin_users(integer) to service_role;

-- Returns detailed usage, billing, artifact metadata, and integrations for one Folio user.
-- Never returns secrets, token hashes, APNs tokens, or artifact file contents.
create or replace function folio.admin_user_detail(p_user uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = folio, pg_catalog
as $$
declare
  v_now timestamptz := now();
  v_email text;
  v_result jsonb;
begin
  select email into v_email from auth.users where id = p_user;

  with month_slots as (
    select to_char((date_trunc('month', v_now at time zone 'UTC') - (n || ' months')::interval), 'YYYY-MM') as period
    from generate_series(5, 0, -1) as n
  ),
  monthly_history as (
    select
      m.period,
      coalesce(u.requests, 0)::bigint as requests,
      coalesce(u.api_requests, 0)::bigint as api_requests,
      coalesce(u.mcp_requests, 0)::bigint as mcp_requests
    from month_slots m
    left join folio.monthly_usage u on u.user_id = p_user and u.period = m.period
    order by m.period
  ),
  user_artifacts as (
    select
      a.slug,
      a.title,
      a.visibility,
      a.head_version,
      a.tags,
      a.max_versions,
      a.created_at,
      a.updated_at,
      coalesce((select sum(b.size)::bigint from folio.blobs b where b.artifact_id = a.id), 0)
        + coalesce((select d.bytes::bigint from folio.artifact_data d where d.artifact_id = a.id), 0) as storage_bytes,
      exists(select 1 from folio.artifact_data d where d.artifact_id = a.id) as has_live_data,
      (select count(*)::bigint from folio.members m where m.artifact_id = a.id) as member_count
    from folio.artifacts a
    where a.owner_id = p_user
    order by a.updated_at desc
    limit 50
  ),
  user_agents as (
    select
      agent,
      via,
      count(*)::bigint as events_total,
      max(created_at) as last_used_at
    from folio.events
    where actor_id = p_user
    group by agent, via
    order by events_total desc
    limit 15
  ),
  recent_events as (
    select
      e.id,
      e.kind,
      e.agent,
      e.via,
      e.summary,
      e.created_at,
      a.slug as artifact_slug,
      a.title as artifact_title
    from folio.events e
    left join folio.artifacts a on a.id = e.artifact_id
    where e.actor_id = p_user
    order by e.id desc
    limit 25
  )
  select jsonb_build_object(
    'user', (
      select jsonb_build_object(
        'user_id', u.id,
        'email', u.email,
        'provider', coalesce(u.raw_app_meta_data->>'provider', 'unknown'),
        'created_at', u.created_at,
        'last_sign_in_at', u.last_sign_in_at,
        'is_admin', exists(select 1 from folio.admins adm where adm.user_id = u.id)
      )
      from auth.users u where u.id = p_user
    ),
    'retention', (
      select jsonb_build_object('max_artifacts', max_artifacts, 'max_versions', max_versions, 'updated_at', updated_at)
      from folio.user_settings where user_id = p_user
    ),
    'purchases', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', id, 'source', source, 'product', product, 'tier', tier,
        'environment', environment, 'expires_at', expires_at,
        'revoked_at', revoked_at, 'signed_at', signed_at, 'updated_at', updated_at
      ) order by updated_at desc)
      from folio.purchases where user_id = p_user
    ), '[]'::jsonb),
    'grant', (
      select jsonb_build_object('email', email, 'until', until, 'note', note, 'granted_at', granted_at)
      from folio.pro_grants
      where v_email is not null and email = lower(v_email)
    ),
    'monthly_history', coalesce((select jsonb_agg(to_jsonb(mh) order by mh.period) from monthly_history mh), '[]'::jsonb),
    'artifacts', coalesce((select jsonb_agg(to_jsonb(ua)) from user_artifacts ua), '[]'::jsonb),
    'tokens', coalesce((
      select jsonb_agg(jsonb_build_object('id', id, 'name', name, 'created_at', created_at, 'last_used_at', last_used_at) order by created_at desc)
      from folio.access_tokens where user_id = p_user
    ), '[]'::jsonb),
    'push_devices', coalesce((
      select jsonb_agg(jsonb_build_object(
        'environment', environment, 'notify_suggestions', notify_suggestions,
        'notify_comments', notify_comments, 'notify_edits', notify_edits,
        'created_at', created_at, 'last_sent_at', last_sent_at
      ) order by created_at desc)
      from folio.push_devices where user_id = p_user
    ), '[]'::jsonb),
    'webhooks', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', id, 'url', url, 'kinds', kinds, 'include_agents', include_agents,
        'last_status', last_status, 'last_error', last_error, 'last_sent_at', last_sent_at,
        'failures', failures, 'created_at', created_at
      ) order by created_at desc)
      from folio.webhooks where user_id = p_user
    ), '[]'::jsonb),
    'agents', coalesce((select jsonb_agg(to_jsonb(ag)) from user_agents ag), '[]'::jsonb),
    'recent_events', coalesce((select jsonb_agg(to_jsonb(re)) from recent_events re), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function folio.admin_user_detail(uuid) from public, anon, authenticated;
grant execute on function folio.admin_user_detail(uuid) to service_role;
