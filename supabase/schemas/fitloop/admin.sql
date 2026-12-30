-- FitLoop admin access and analytics RPCs.
--
-- Admin privileges live in fitloop.admins and can ONLY be granted or revoked via the manual CLI
-- (projects/fitloop/scripts/make_admin.sh) using the service_role key — never through the web UI,
-- REST API, or MCP. The Worker checks this table after verifying a Supabase user session (never a
-- paired glasses `fld_` token or agent `fla_` token), and then calls the service_role-only RPCs.
--
-- Never add triggers on auth.users: auth.users is shared across projects in this monorepo.

create table fitloop.admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  note text,
  granted_at timestamptz not null default now()
);

comment on table fitloop.admins is 'Users allowed to open the FitLoop /admin/ business dashboard; managed only via projects/fitloop/scripts/make_admin.sh';

alter table fitloop.admins enable row level security;
grant select, insert, update, delete on table fitloop.admins to service_role;

-- ---------------------------------------------------------------------------
-- 1. Executive & operational overview for /admin/
-- ---------------------------------------------------------------------------
create or replace function fitloop.admin_overview(p_days integer default 30)
returns jsonb
language plpgsql
security definer
set search_path = fitloop, pg_catalog
as $$
declare
  v_days integer := greatest(7, least(coalesce(p_days, 30), 365));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with
  touches as (
    select user_id, created_at as ts from fitloop.profiles
    union all
    select user_id, updated_at from fitloop.profiles
    union all
    select user_id, published_at from fitloop.plans
    union all
    select user_id, at from fitloop.checkins
    union all
    select user_id, created_at from fitloop.feedback
    union all
    select user_id, addressed_at from fitloop.feedback where addressed_at is not null
    union all
    select user_id, updated_at from fitloop.vitals
    union all
    select user_id, created_at from fitloop.photos
    union all
    select user_id, updated_at from fitloop.live
    union all
    select user_id, created_at from fitloop.pairing_codes
    union all
    select user_id, created_at from fitloop.device_tokens
    union all
    select user_id, last_used_at from fitloop.device_tokens where last_used_at is not null
    union all
    select user_id, created_at from fitloop.access_tokens
    union all
    select user_id, last_used_at from fitloop.access_tokens where last_used_at is not null
    union all
    select user_id, signed_at from fitloop.purchases
    union all
    select user_id, created_at from fitloop.billing_customers
    union all
    select user_id, granted_at from fitloop.admins
  ),
  fitloop_users as (
    select
      t.user_id,
      min(t.ts) as first_seen_at,
      max(t.ts) as last_active_at,
      lower(u.email) as email
    from touches t
    left join auth.users u on u.id = t.user_id
    group by t.user_id, u.email
  ),
  live_prod_purchases as (
    select distinct on (user_id, source)
      user_id,
      source,
      tier,
      expires_at
    from fitloop.purchases
    where revoked_at is null
      and lower(environment) = 'production'
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id, source,
      case tier when 'lifetime' then 2 when 'annual' then 1 else 0 end desc,
      expires_at desc nulls last
  ),
  live_grants as (
    select email, until
    from fitloop.pro_grants
    where until is null or until > v_now
  ),
  user_plans as (
    select
      fu.user_id,
      exists (select 1 from live_prod_purchases p where p.user_id = fu.user_id) as is_paying,
      (
        exists (select 1 from live_prod_purchases p where p.user_id = fu.user_id)
        or (fu.email is not null and exists (select 1 from live_grants g where g.email = fu.email))
      ) as is_pro
    from fitloop_users fu
  ),
  daily_series as (
    select d::date as day
    from generate_series((v_now at time zone 'utc')::date - (v_days - 1), (v_now at time zone 'utc')::date, interval '1 day') as d
  ),
  daily_active as (
    select (ts at time zone 'utc')::date as day, count(distinct user_id)::int as cnt
    from touches
    where ts >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  ),
  daily_new as (
    select (first_seen_at at time zone 'utc')::date as day, count(*)::int as cnt
    from fitloop_users
    where first_seen_at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  ),
  daily_checkins as (
    select (at at time zone 'utc')::date as day, count(*)::int as cnt
    from fitloop.checkins
    where at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  ),
  daily_plans as (
    select (published_at at time zone 'utc')::date as day, count(*)::int as cnt
    from fitloop.plans
    where published_at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  ),
  daily_feedback as (
    select (created_at at time zone 'utc')::date as day, count(*)::int as cnt
    from fitloop.feedback
    where created_at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  )
  select jsonb_build_object(
    'generated_at', v_now,
    'window_days', v_days,
    'users', jsonb_build_object(
      'total', (select count(*)::int from fitloop_users),
      'new_7d', (select count(*)::int from fitloop_users where first_seen_at >= v_now - interval '7 days'),
      'new_30d', (select count(*)::int from fitloop_users where first_seen_at >= v_now - interval '30 days'),
      'dau', (select count(*)::int from fitloop_users where last_active_at >= v_now - interval '1 day'),
      'wau', (select count(*)::int from fitloop_users where last_active_at >= v_now - interval '7 days'),
      'mau', (select count(*)::int from fitloop_users where last_active_at >= v_now - interval '30 days'),
      'returning_30d', (select count(*)::int from fitloop_users where first_seen_at < v_now - interval '7 days' and last_active_at >= v_now - interval '30 days'),
      'admins', (select count(*)::int from fitloop.admins)
    ),
    'monetization', jsonb_build_object(
      'paying_users', (select count(*)::int from user_plans where is_paying),
      'pro_users', (select count(*)::int from user_plans where is_pro),
      'stripe', jsonb_build_object(
        'active_annual', (select count(*)::int from live_prod_purchases where source = 'stripe' and tier = 'annual'),
        'active_lifetime', (select count(*)::int from live_prod_purchases where source = 'stripe' and tier = 'lifetime'),
        'customers', (select count(*)::int from fitloop.billing_customers)
      ),
      'app_store', jsonb_build_object(
        'active_annual', (select count(*)::int from live_prod_purchases where source = 'app_store' and tier = 'annual'),
        'active_lifetime', (select count(*)::int from live_prod_purchases where source = 'app_store' and tier = 'lifetime'),
        'sandbox_active', (select count(distinct user_id)::int from fitloop.purchases where source = 'app_store' and lower(environment) <> 'production' and revoked_at is null and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))),
        'revoked', (select count(*)::int from fitloop.purchases where source = 'app_store' and revoked_at is not null)
      ),
      'play', jsonb_build_object(
        'active_annual', (select count(*)::int from live_prod_purchases where source = 'play' and tier = 'annual'),
        'active_lifetime', (select count(*)::int from live_prod_purchases where source = 'play' and tier = 'lifetime'),
        'revoked', (select count(*)::int from fitloop.purchases where source = 'play' and revoked_at is not null)
      ),
      'grants', jsonb_build_object(
        'active', (select count(*)::int from live_grants),
        'total', (select count(*)::int from fitloop.pro_grants)
      ),
      'billing_events_30d', (select count(*)::int from fitloop.billing_events where received_at >= v_now - interval '30 days'),
      'recent_billing_events', coalesce((
        select jsonb_agg(jsonb_build_object(
          'id', e.id,
          'user_id', e.user_id,
          'email', u.email,
          'type', e.type,
          'received_at', e.received_at
        ) order by e.received_at desc)
        from (
          select id, user_id, type, received_at
          from fitloop.billing_events
          order by received_at desc
          limit 12
        ) e
        left join auth.users u on u.id = e.user_id
      ), '[]'::jsonb)
    ),
    'plans', jsonb_build_object(
      'total_versions', (select count(*)::int from fitloop.plans),
      'versions_30d', (select count(*)::int from fitloop.plans where published_at >= v_now - interval '30 days'),
      'users_with_plan', (select count(distinct user_id)::int from fitloop.plans)
    ),
    'checkins', jsonb_build_object(
      'total', (select count(*)::int from fitloop.checkins),
      'last_7d', (select count(*)::int from fitloop.checkins where at >= v_now - interval '7 days'),
      'last_30d', (select count(*)::int from fitloop.checkins where at >= v_now - interval '30 days'),
      'users_30d', (select count(distinct user_id)::int from fitloop.checkins where at >= v_now - interval '30 days'),
      'by_kind_30d', coalesce((
        select jsonb_agg(jsonb_build_object('kind', kind, 'count', cnt) order by cnt desc)
        from (
          select kind, count(*)::int as cnt
          from fitloop.checkins
          where at >= v_now - interval '30 days'
          group by kind
        ) s
      ), '[]'::jsonb),
      'by_status_30d', coalesce((
        select jsonb_agg(jsonb_build_object('status', status, 'count', cnt) order by cnt desc)
        from (
          select status, count(*)::int as cnt
          from fitloop.checkins
          where at >= v_now - interval '30 days'
          group by status
        ) s
      ), '[]'::jsonb),
      'by_source_30d', coalesce((
        select jsonb_agg(jsonb_build_object('source', source, 'count', cnt) order by cnt desc)
        from (
          select source, count(*)::int as cnt
          from fitloop.checkins
          where at >= v_now - interval '30 days'
          group by source
        ) s
      ), '[]'::jsonb)
    ),
    'feedback', jsonb_build_object(
      'total', (select count(*)::int from fitloop.feedback),
      'open', (select count(*)::int from fitloop.feedback where status = 'open'),
      'addressed', (select count(*)::int from fitloop.feedback where status = 'addressed'),
      'created_30d', (select count(*)::int from fitloop.feedback where created_at >= v_now - interval '30 days'),
      'addressed_30d', (select count(*)::int from fitloop.feedback where addressed_at >= v_now - interval '30 days')
    ),
    'vitals', jsonb_build_object(
      'total', (select count(*)::int from fitloop.vitals),
      'last_30d', (select count(*)::int from fitloop.vitals where updated_at >= v_now - interval '30 days'),
      'users_with_vitals', (select count(distinct user_id)::int from fitloop.vitals),
      'by_source', coalesce((
        select jsonb_agg(jsonb_build_object('source', source, 'count', cnt) order by cnt desc)
        from (
          select source, count(*)::int as cnt
          from fitloop.vitals
          group by source
        ) s
      ), '[]'::jsonb),
      'top_metrics', coalesce((
        select jsonb_agg(jsonb_build_object('metric', metric, 'count', cnt) order by cnt desc)
        from (
          select metric, count(*)::int as cnt
          from fitloop.vitals
          group by metric
          order by count(*) desc
          limit 8
        ) s
      ), '[]'::jsonb)
    ),
    'photos', jsonb_build_object(
      'total', (select count(*)::int from fitloop.photos),
      'last_30d', (select count(*)::int from fitloop.photos where created_at >= v_now - interval '30 days'),
      'users_with_photos', (select count(distinct user_id)::int from fitloop.photos)
    ),
    'devices', jsonb_build_object(
      'glasses_total', (select count(*)::int from fitloop.device_tokens),
      'glasses_active_30d', (select count(*)::int from fitloop.device_tokens where last_used_at >= v_now - interval '30 days'),
      'users_with_glasses', (select count(distinct user_id)::int from fitloop.device_tokens),
      'agent_tokens_total', (select count(*)::int from fitloop.access_tokens),
      'agent_tokens_active_30d', (select count(*)::int from fitloop.access_tokens where last_used_at >= v_now - interval '30 days'),
      'users_with_agent_tokens', (select count(distinct user_id)::int from fitloop.access_tokens),
      'pairings_30d', (select count(*)::int from fitloop.pairing_codes where used_at >= v_now - interval '30 days'),
      'live_hr_users_30d', (select count(*)::int from fitloop.live where updated_at >= v_now - interval '30 days')
    ),
    'funnel', jsonb_build_object(
      'total_users', (select count(*)::int from fitloop_users),
      'with_profile', (select count(*)::int from fitloop.profiles),
      'with_plan', (select count(distinct user_id)::int from fitloop.plans),
      'with_checkin', (select count(distinct user_id)::int from fitloop.checkins),
      'with_feedback_or_vitals', (
        select count(distinct u_id)::int from (
          select user_id as u_id from fitloop.feedback
          union
          select user_id as u_id from fitloop.vitals
        ) s
      ),
      'with_glasses_or_token', (
        select count(distinct u_id)::int from (
          select user_id as u_id from fitloop.device_tokens
          union
          select user_id as u_id from fitloop.access_tokens
        ) s
      ),
      'pro_users', (select count(*)::int from user_plans where is_pro)
    ),
    'daily', coalesce((
      select jsonb_agg(jsonb_build_object(
        'day', to_char(ds.day, 'YYYY-MM-DD'),
        'active_users', coalesce(da.cnt, 0),
        'new_users', coalesce(dn.cnt, 0),
        'checkins', coalesce(dc.cnt, 0),
        'plans_published', coalesce(dp.cnt, 0),
        'feedback_created', coalesce(df.cnt, 0)
      ) order by ds.day asc)
      from daily_series ds
      left join daily_active da on da.day = ds.day
      left join daily_new dn on dn.day = ds.day
      left join daily_checkins dc on dc.day = ds.day
      left join daily_plans dp on dp.day = ds.day
      left join daily_feedback df on df.day = ds.day
    ), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;

-- ---------------------------------------------------------------------------
-- 2. User directory for /admin/
-- ---------------------------------------------------------------------------
create or replace function fitloop.admin_users(p_limit integer default 500)
returns jsonb
language plpgsql
security definer
set search_path = fitloop, pg_catalog
as $$
declare
  v_limit integer := greatest(1, least(coalesce(p_limit, 500), 2000));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with
  touches as (
    select user_id, created_at as ts from fitloop.profiles
    union all
    select user_id, updated_at from fitloop.profiles
    union all
    select user_id, published_at from fitloop.plans
    union all
    select user_id, at from fitloop.checkins
    union all
    select user_id, created_at from fitloop.feedback
    union all
    select user_id, addressed_at from fitloop.feedback where addressed_at is not null
    union all
    select user_id, updated_at from fitloop.vitals
    union all
    select user_id, created_at from fitloop.photos
    union all
    select user_id, updated_at from fitloop.live
    union all
    select user_id, created_at from fitloop.pairing_codes
    union all
    select user_id, created_at from fitloop.device_tokens
    union all
    select user_id, last_used_at from fitloop.device_tokens where last_used_at is not null
    union all
    select user_id, created_at from fitloop.access_tokens
    union all
    select user_id, last_used_at from fitloop.access_tokens where last_used_at is not null
    union all
    select user_id, signed_at from fitloop.purchases
    union all
    select user_id, created_at from fitloop.billing_customers
    union all
    select user_id, granted_at from fitloop.admins
  ),
  fitloop_users as (
    select
      t.user_id,
      min(t.ts) as first_seen_at,
      max(t.ts) as last_active_at,
      u.email,
      lower(u.email) as email_lc
    from touches t
    left join auth.users u on u.id = t.user_id
    group by t.user_id, u.email
  ),
  plan_candidates as (
    select
      p.user_id,
      p.tier,
      p.source,
      case when p.tier = 'lifetime' then null else p.expires_at end as expires_at,
      (lower(p.environment) = 'production') as is_paying
    from fitloop.purchases p
    where p.revoked_at is null
      and (p.tier = 'lifetime' or (p.expires_at is not null and p.expires_at > v_now))
    union all
    select
      fu.user_id,
      case when g.until is null then 'lifetime' else 'annual' end as tier,
      'grant' as source,
      g.until as expires_at,
      false as is_paying
    from fitloop_users fu
    join fitloop.pro_grants g on g.email = fu.email_lc
    where g.until is null or g.until > v_now
  ),
  best_plan as (
    select distinct on (user_id)
      user_id,
      tier,
      source,
      expires_at,
      bool_or(is_paying) over (partition by user_id) as is_paying
    from plan_candidates
    order by user_id,
      case tier when 'lifetime' then 2 when 'annual' then 1 else 0 end desc,
      expires_at desc nulls last
  ),
  plan_agg as (
    select user_id, count(*)::int as plan_versions, max(published_at) as latest_plan_at
    from fitloop.plans
    group by user_id
  ),
  checkin_agg as (
    select
      user_id,
      count(*)::int as checkins_total,
      count(*) filter (where at >= v_now - interval '30 days')::int as checkins_30d
    from fitloop.checkins
    group by user_id
  ),
  fb_agg as (
    select
      user_id,
      count(*)::int as feedback_total,
      count(*) filter (where status = 'open')::int as feedback_open
    from fitloop.feedback
    group by user_id
  ),
  vital_agg as (
    select user_id, count(*) filter (where updated_at >= v_now - interval '30 days')::int as vitals_30d
    from fitloop.vitals
    group by user_id
  ),
  photo_agg as (
    select user_id, count(*)::int as photos_total
    from fitloop.photos
    group by user_id
  ),
  dev_agg as (
    select user_id, count(*)::int as glasses_paired
    from fitloop.device_tokens
    group by user_id
  ),
  tok_agg as (
    select user_id, count(*)::int as agent_tokens
    from fitloop.access_tokens
    group by user_id
  ),
  ranked as (
    select
      fu.user_id,
      fu.email,
      (ad.user_id is not null) as is_admin,
      coalesce(bp.tier, 'free') as plan_tier,
      bp.source as plan_source,
      bp.expires_at as plan_expires_at,
      coalesce(bp.is_paying, false) as is_paying,
      fu.first_seen_at,
      fu.last_active_at,
      (pr.settings ->> 'timezone') as timezone,
      coalesce(pa.plan_versions, 0) as plan_versions,
      pa.latest_plan_at,
      coalesce(ca.checkins_total, 0) as checkins_total,
      coalesce(ca.checkins_30d, 0) as checkins_30d,
      coalesce(fa.feedback_total, 0) as feedback_total,
      coalesce(fa.feedback_open, 0) as feedback_open,
      coalesce(va.vitals_30d, 0) as vitals_30d,
      coalesce(pha.photos_total, 0) as photos_total,
      coalesce(da.glasses_paired, 0) as glasses_paired,
      coalesce(ta.agent_tokens, 0) as agent_tokens
    from fitloop_users fu
    left join fitloop.admins ad on ad.user_id = fu.user_id
    left join fitloop.profiles pr on pr.user_id = fu.user_id
    left join best_plan bp on bp.user_id = fu.user_id
    left join plan_agg pa on pa.user_id = fu.user_id
    left join checkin_agg ca on ca.user_id = fu.user_id
    left join fb_agg fa on fa.user_id = fu.user_id
    left join vital_agg va on va.user_id = fu.user_id
    left join photo_agg pha on pha.user_id = fu.user_id
    left join dev_agg da on da.user_id = fu.user_id
    left join tok_agg ta on ta.user_id = fu.user_id
    order by fu.last_active_at desc nulls last, fu.first_seen_at desc
    limit v_limit
  )
  select coalesce(jsonb_agg(to_jsonb(ranked)), '[]'::jsonb)
  into v_result
  from ranked;

  return v_result;
end;
$$;

-- ---------------------------------------------------------------------------
-- 3. Single-user detail drill-down for /admin/
-- ---------------------------------------------------------------------------
create or replace function fitloop.admin_user_detail(p_user uuid)
returns jsonb
language plpgsql
security definer
set search_path = fitloop, pg_catalog
as $$
declare
  v_now timestamptz := now();
  v_user record;
  v_admin record;
  v_profile record;
  v_grant record;
  v_best record;
  v_plan_tier text := 'free';
  v_plan_source text := null;
  v_plan_expires timestamptz := null;
begin
  select id, email, created_at, last_sign_in_at
  into v_user
  from auth.users
  where id = p_user;

  if not found then
    return null;
  end if;

  select note, granted_at into v_admin from fitloop.admins where user_id = p_user;
  select created_at, updated_at, (settings ->> 'timezone') as timezone
  into v_profile
  from fitloop.profiles
  where user_id = p_user;

  if v_user.email is not null then
    select until, note, granted_at
    into v_grant
    from fitloop.pro_grants
    where email = lower(v_user.email);
  end if;

  with candidates as (
    select
      p.tier,
      p.source,
      case when p.tier = 'lifetime' then null else p.expires_at end as expires_at
    from fitloop.purchases p
    where p.user_id = p_user
      and p.revoked_at is null
      and (p.tier = 'lifetime' or (p.expires_at is not null and p.expires_at > v_now))
    union all
    select
      case when g.until is null then 'lifetime' else 'annual' end as tier,
      'grant' as source,
      g.until as expires_at
    from fitloop.pro_grants g
    where v_user.email is not null
      and g.email = lower(v_user.email)
      and (g.until is null or g.until > v_now)
  )
  select tier, source, expires_at
  into v_best
  from candidates
  order by case tier when 'lifetime' then 2 when 'annual' then 1 else 0 end desc,
    expires_at desc nulls last
  limit 1;

  if found then
    v_plan_tier := v_best.tier;
    v_plan_source := v_best.source;
    v_plan_expires := v_best.expires_at;
  end if;

  return jsonb_build_object(
    'user', jsonb_build_object(
      'user_id', v_user.id,
      'email', v_user.email,
      'created_at', v_user.created_at,
      'last_sign_in_at', v_user.last_sign_in_at,
      'timezone', v_profile.timezone,
      'is_admin', (v_admin.granted_at is not null),
      'admin_note', v_admin.note,
      'admin_granted_at', v_admin.granted_at,
      'plan_tier', v_plan_tier,
      'plan_source', v_plan_source,
      'plan_expires_at', v_plan_expires
    ),
    'purchases', coalesce((
      select jsonb_agg(jsonb_build_object(
        'source', p.source,
        'product', p.product,
        'tier', p.tier,
        'environment', p.environment,
        'expires_at', p.expires_at,
        'revoked_at', p.revoked_at,
        'signed_at', p.signed_at
      ) order by p.signed_at desc)
      from fitloop.purchases p
      where p.user_id = p_user
    ), '[]'::jsonb),
    'pro_grant', case when v_grant.granted_at is null then null else jsonb_build_object(
      'until', v_grant.until,
      'note', v_grant.note,
      'granted_at', v_grant.granted_at
    ) end,
    'counts', jsonb_build_object(
      'plan_versions', (select count(*)::int from fitloop.plans where user_id = p_user),
      'checkins_total', (select count(*)::int from fitloop.checkins where user_id = p_user),
      'checkins_30d', (select count(*)::int from fitloop.checkins where user_id = p_user and at >= v_now - interval '30 days'),
      'feedback_open', (select count(*)::int from fitloop.feedback where user_id = p_user and status = 'open'),
      'feedback_addressed', (select count(*)::int from fitloop.feedback where user_id = p_user and status = 'addressed'),
      'vitals_total', (select count(*)::int from fitloop.vitals where user_id = p_user),
      'photos_total', (select count(*)::int from fitloop.photos where user_id = p_user),
      'glasses_paired', (select count(*)::int from fitloop.device_tokens where user_id = p_user),
      'agent_tokens', (select count(*)::int from fitloop.access_tokens where user_id = p_user)
    ),
    'plans', coalesce((
      select jsonb_agg(jsonb_build_object(
        'version', pl.version,
        'starts_on', pl.starts_on,
        'change_note', pl.change_note,
        'published_by', pl.published_by,
        'published_at', pl.published_at
      ) order by pl.version desc)
      from (
        select version, starts_on, change_note, published_by, published_at
        from fitloop.plans
        where user_id = p_user
        order by version desc
        limit 15
      ) pl
    ), '[]'::jsonb),
    'devices', coalesce((
      select jsonb_agg(jsonb_build_object(
        'label', d.label,
        'created_at', d.created_at,
        'last_used_at', d.last_used_at
      ) order by d.created_at desc)
      from fitloop.device_tokens d
      where d.user_id = p_user
    ), '[]'::jsonb),
    'access_tokens', coalesce((
      select jsonb_agg(jsonb_build_object(
        'name', tk.name,
        'created_at', tk.created_at,
        'last_used_at', tk.last_used_at
      ) order by tk.created_at desc)
      from fitloop.access_tokens tk
      where tk.user_id = p_user
    ), '[]'::jsonb),
    'recent_billing_events', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', e.id,
        'type', e.type,
        'received_at', e.received_at
      ) order by e.received_at desc)
      from (
        select id, type, received_at
        from fitloop.billing_events
        where user_id = p_user
        order by received_at desc
        limit 10
      ) e
    ), '[]'::jsonb)
  );
end;
$$;

revoke all on function fitloop.admin_overview(integer) from public, anon, authenticated;
grant execute on function fitloop.admin_overview(integer) to service_role;

revoke all on function fitloop.admin_users(integer) from public, anon, authenticated;
grant execute on function fitloop.admin_users(integer) to service_role;

revoke all on function fitloop.admin_user_detail(uuid) from public, anon, authenticated;
grant execute on function fitloop.admin_user_detail(uuid) to service_role;
