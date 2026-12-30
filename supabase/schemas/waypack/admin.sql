-- Waypack admin access and analytics RPCs.
--
-- Admin privileges live in waypack.admins and can ONLY be granted or revoked via the manual CLI
-- (projects/waypack/scripts/make_admin.sh) using the service_role key — never through the web UI,
-- REST API, or MCP. The Worker checks this table after verifying a browser session cookie (or
-- Supabase JWT; never a wpk_ personal API token), and then calls the service_role-only RPCs below.
--
-- Never add triggers on auth.users: auth.users is shared across projects in this monorepo.

create table waypack.admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  note text,
  granted_at timestamptz not null default now()
);

comment on table waypack.admins is 'Users allowed to open the Waypack /admin business dashboard; managed only via projects/waypack/scripts/make_admin.sh';

alter table waypack.admins enable row level security;
grant select, insert, update, delete on table waypack.admins to service_role;

-- ---------------------------------------------------------------------------
-- 1. Executive & operational overview for /admin
-- ---------------------------------------------------------------------------
create or replace function waypack.admin_overview(p_days integer default 30)
returns jsonb
language plpgsql
security definer
set search_path = waypack, pg_catalog
as $$
declare
  v_days integer := greatest(7, least(coalesce(p_days, 30), 365));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with
  touches as (
    select id as user_id, created_at as ts from waypack.profiles
    union all
    select user_id, created_at from waypack.trips
    union all
    select user_id, updated_at from waypack.trips
    union all
    select t.user_id, v.created_at from waypack.trip_versions v join waypack.trips t on t.id = v.trip_id
    union all
    select user_id, created_at from waypack.trip_previews
    union all
    select user_id, updated_at from waypack.trip_previews
    union all
    select user_id, created_at from waypack.trip_shares
    union all
    select user_id, updated_at from waypack.trip_shares
    union all
    select user_id, joined_at from waypack.trip_members
    union all
    select user_id, created_at from waypack.trip_templates
    union all
    select user_id, updated_at from waypack.trip_templates
    union all
    select reporter_id, created_at from waypack.template_reports
    union all
    select user_id, created_at from waypack.template_blocks
    union all
    select user_id, updated_at from waypack.place_bookings
    union all
    select user_id, created_at from waypack.place_price_snapshots
    union all
    select user_id, created_at from waypack.uploads
    union all
    select user_id, created_at from waypack.api_tokens
    union all
    select user_id, last_used_at from waypack.api_tokens where last_used_at is not null
    union all
    select user_id, updated_at from waypack.entitlements
    union all
    select user_id, signed_at from waypack.app_store_purchases
    union all
    select user_id, granted_at from waypack.admins
  ),
  waypack_users as (
    select
      t.user_id,
      min(t.ts) as first_seen_at,
      max(t.ts) as last_active_at,
      lower(u.email) as email
    from touches t
    left join auth.users u on u.id = t.user_id
    group by t.user_id, u.email
  ),
  stripe_live as (
    select
      user_id,
      tier,
      expires_at,
      source
    from waypack.entitlements
    where active = true
      and tier <> 'free'
      and (tier = 'lifetime' or expires_at is null or expires_at >= v_now)
  ),
  apple_live_prod as (
    select distinct on (user_id)
      user_id,
      tier,
      expires_at
    from waypack.app_store_purchases
    where revoked_at is null
      and environment = 'Production'
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id,
      case tier when 'lifetime' then 2 when 'annual' then 1 else 0 end desc,
      expires_at desc nulls last
  ),
  live_grants as (
    select email, until
    from waypack.pro_grants
    where until is null or until > v_now
  ),
  user_plans as (
    select
      wu.user_id,
      (
        exists (select 1 from stripe_live s where s.user_id = wu.user_id and coalesce(s.source, 'stripe') <> 'manual')
        or exists (select 1 from apple_live_prod a where a.user_id = wu.user_id)
      ) as is_paying,
      (
        exists (select 1 from stripe_live s where s.user_id = wu.user_id)
        or exists (select 1 from apple_live_prod a where a.user_id = wu.user_id)
        or (wu.email is not null and exists (select 1 from live_grants g where g.email = wu.email))
      ) as is_pro
    from waypack_users wu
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
    from waypack_users
    where first_seen_at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  ),
  daily_trips as (
    select (created_at at time zone 'utc')::date as day, count(*)::int as cnt
    from waypack.trips
    where created_at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  ),
  daily_versions as (
    select (created_at at time zone 'utc')::date as day, count(*)::int as cnt
    from waypack.trip_versions
    where created_at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  ),
  daily_uploads as (
    select (created_at at time zone 'utc')::date as day, count(*)::int as cnt
    from waypack.uploads
    where created_at >= ((v_now at time zone 'utc')::date - (v_days - 1))::timestamp at time zone 'utc'
    group by 1
  )
  select jsonb_build_object(
    'generated_at', v_now,
    'window_days', v_days,
    'users', jsonb_build_object(
      'total', (select count(*)::int from waypack_users),
      'new_7d', (select count(*)::int from waypack_users where first_seen_at >= v_now - interval '7 days'),
      'new_30d', (select count(*)::int from waypack_users where first_seen_at >= v_now - interval '30 days'),
      'dau', (select count(*)::int from waypack_users where last_active_at >= v_now - interval '1 day'),
      'wau', (select count(*)::int from waypack_users where last_active_at >= v_now - interval '7 days'),
      'mau', (select count(*)::int from waypack_users where last_active_at >= v_now - interval '30 days'),
      'returning_30d', (select count(*)::int from waypack_users where first_seen_at < v_now - interval '7 days' and last_active_at >= v_now - interval '30 days'),
      'admins', (select count(*)::int from waypack.admins)
    ),
    'monetization', jsonb_build_object(
      'paying_users', (select count(*)::int from user_plans where is_paying),
      'pro_users', (select count(*)::int from user_plans where is_pro),
      'stripe', jsonb_build_object(
        'active_annual', (select count(*)::int from stripe_live where coalesce(source, 'stripe') <> 'manual' and tier = 'annual'),
        'active_lifetime', (select count(*)::int from stripe_live where coalesce(source, 'stripe') <> 'manual' and tier = 'lifetime'),
        'customers', (select count(*)::int from waypack.entitlements where stripe_customer_id is not null),
        'active_subscriptions', (select count(*)::int from waypack.entitlements where stripe_subscription_id is not null and active = true and tier = 'annual' and (expires_at is null or expires_at >= v_now)),
        'expired_or_inactive', (select count(*)::int from waypack.entitlements where coalesce(source, 'stripe') = 'stripe' and tier <> 'free' and (active = false or (tier = 'annual' and expires_at < v_now)))
      ),
      'app_store', jsonb_build_object(
        'active_annual', (select count(*)::int from apple_live_prod where tier = 'annual'),
        'active_lifetime', (select count(*)::int from apple_live_prod where tier = 'lifetime'),
        'sandbox_active', (select count(distinct user_id)::int from waypack.app_store_purchases where environment <> 'Production' and revoked_at is null and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))),
        'revoked', (select count(*)::int from waypack.app_store_purchases where revoked_at is not null)
      ),
      'manual', jsonb_build_object(
        'active_annual', (select count(*)::int from stripe_live where source = 'manual' and tier = 'annual'),
        'active_lifetime', (select count(*)::int from stripe_live where source = 'manual' and tier = 'lifetime')
      ),
      'grants', jsonb_build_object(
        'active', (select count(*)::int from live_grants),
        'total', (select count(*)::int from waypack.pro_grants)
      ),
      'billing_events_30d', (select count(*)::int from waypack.billing_events where received_at >= v_now - interval '30 days'),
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
          from waypack.billing_events
          order by received_at desc
          limit 12
        ) e
        left join auth.users u on u.id = e.user_id
      ), '[]'::jsonb)
    ),
    'trips', jsonb_build_object(
      'total', (select count(*)::int from waypack.trips where deleted_at is null),
      'active_upcoming', (select count(*)::int from waypack.trips where deleted_at is null and (end_date is null or end_date >= (v_now at time zone 'utc')::date)),
      'past', (select count(*)::int from waypack.trips where deleted_at is null and end_date < (v_now at time zone 'utc')::date),
      'deleted', (select count(*)::int from waypack.trips where deleted_at is not null),
      'ready', (select count(*)::int from waypack.trips where deleted_at is null and status = 'ready'),
      'processing', (select count(*)::int from waypack.trips where deleted_at is null and status = 'processing'),
      'failed', (select count(*)::int from waypack.trips where deleted_at is null and status = 'failed'),
      'created_30d', (select count(*)::int from waypack.trips where created_at >= v_now - interval '30 days')
    ),
    'versions', jsonb_build_object(
      'total', (select count(*)::int from waypack.trip_versions),
      'created_30d', (select count(*)::int from waypack.trip_versions where created_at >= v_now - interval '30 days'),
      'bundle_bytes', (select coalesce(sum(bundle_bytes), 0)::bigint from waypack.trip_versions)
    ),
    'previews', jsonb_build_object(
      'total', (select count(*)::int from waypack.trip_previews),
      'active', (select count(*)::int from waypack.trip_previews where expires_at > v_now),
      'published', (select count(*)::int from waypack.trip_previews where published_version is not null),
      'bytes', (select coalesce(sum(bytes), 0)::bigint from waypack.trip_previews where expires_at > v_now)
    ),
    'shares', jsonb_build_object(
      'live', (select count(*)::int from waypack.trip_shares where revoked_at is null),
      'revoked', (select count(*)::int from waypack.trip_shares where revoked_at is not null),
      'total_remixes', (select coalesce(sum(remix_count), 0)::int from waypack.trip_shares)
    ),
    'companions', jsonb_build_object(
      'members', (select count(*)::int from waypack.trip_members),
      'trips_with_companions', (select count(distinct trip_id)::int from waypack.trip_members),
      'active_invites', (select count(*)::int from waypack.trip_invites where expires_at > v_now)
    ),
    'gallery', jsonb_build_object(
      'published', (select count(*)::int from waypack.trip_templates where status = 'published' and moderated_at is null),
      'draft', (select count(*)::int from waypack.trip_templates where status = 'draft'),
      'hidden', (select count(*)::int from waypack.trip_templates where status = 'hidden'),
      'moderated', (select count(*)::int from waypack.trip_templates where moderated_at is not null),
      'total_remixes', (select coalesce(sum(remix_count), 0)::int from waypack.trip_templates),
      'open_reports', (select count(*)::int from waypack.template_reports where resolved_at is null),
      'total_reports', (select count(*)::int from waypack.template_reports),
      'blocks', (select count(*)::int from waypack.template_blocks)
    ),
    'open_report_queue', coalesce((
      select jsonb_agg(jsonb_build_object(
        'slug', q.slug,
        'title', q.title,
        'open_count', q.open_count,
        'moderated', q.moderated,
        'latest_report_at', q.latest_report_at,
        'reasons', q.reasons
      ) order by q.open_count desc, q.latest_report_at desc)
      from (
        select
          tt.slug,
          tt.title,
          count(r.id)::int as open_count,
          (tt.moderated_at is not null) as moderated,
          max(r.created_at) as latest_report_at,
          array_agg(distinct r.reason order by r.reason) as reasons
        from waypack.template_reports r
        join waypack.trip_templates tt on tt.id = r.template_id
        where r.resolved_at is null
        group by tt.id, tt.slug, tt.title, tt.moderated_at
        order by count(r.id) desc, max(r.created_at) desc
        limit 20
      ) q
    ), '[]'::jsonb),
    'top_templates', coalesce((
      select jsonb_agg(jsonb_build_object(
        'slug', tt.slug,
        'title', tt.title,
        'remix_count', tt.remix_count,
        'published_at', tt.published_at,
        'author_email', u.email
      ) order by tt.remix_count desc, tt.published_at desc nulls last)
      from (
        select slug, title, remix_count, published_at, user_id
        from waypack.trip_templates
        where status = 'published' and moderated_at is null
        order by remix_count desc, published_at desc nulls last
        limit 8
      ) tt
      left join auth.users u on u.id = tt.user_id
    ), '[]'::jsonb),
    'planning', jsonb_build_object(
      'bookings_total', (select count(*)::int from waypack.place_bookings),
      'bookings_booked', (select count(*)::int from waypack.place_bookings where status = 'booked'),
      'bookings_held', (select count(*)::int from waypack.place_bookings where status = 'held'),
      'price_snapshots', (select count(*)::int from waypack.place_price_snapshots)
    ),
    'agents', jsonb_build_object(
      'active_tokens', (select count(*)::int from waypack.api_tokens where revoked_at is null),
      'revoked_tokens', (select count(*)::int from waypack.api_tokens where revoked_at is not null),
      'tokens_used_30d', (select count(*)::int from waypack.api_tokens where revoked_at is null and last_used_at >= v_now - interval '30 days'),
      'users_with_tokens', (select count(distinct user_id)::int from waypack.api_tokens where revoked_at is null),
      'uploads_30d', (select count(*)::int from waypack.uploads where created_at >= v_now - interval '30 days'),
      'uploads_failed_30d', (select count(*)::int from waypack.uploads where status = 'failed' and created_at >= v_now - interval '30 days')
    ),
    'maps', jsonb_build_object(
      'ready_extracts', (select count(*)::int from waypack.map_extracts where status = 'ready'),
      'failed_extracts', (select count(*)::int from waypack.map_extracts where status = 'failed'),
      'tiles_bytes', (select coalesce(sum(tiles_bytes), 0)::bigint from waypack.map_extracts where status = 'ready')
    ),
    'funnel', jsonb_build_object(
      'total_users', (select count(*)::int from waypack_users),
      'with_trip', (select count(distinct user_id)::int from waypack.trips where deleted_at is null),
      'with_published_version', (select count(distinct user_id)::int from waypack.trips where deleted_at is null and current_version > 0),
      'with_api_token', (select count(distinct user_id)::int from waypack.api_tokens),
      'with_share_or_gallery', (
        select count(distinct u_id)::int from (
          select user_id as u_id from waypack.trip_shares
          union
          select user_id as u_id from waypack.trip_templates
          union
          select t.user_id as u_id from waypack.trip_members m join waypack.trips t on t.id = m.trip_id
        ) s
      ),
      'pro_users', (select count(*)::int from user_plans where is_pro)
    ),
    'daily', coalesce((
      select jsonb_agg(jsonb_build_object(
        'day', to_char(ds.day, 'YYYY-MM-DD'),
        'active_users', coalesce(da.cnt, 0),
        'new_users', coalesce(dn.cnt, 0),
        'trips_created', coalesce(dt.cnt, 0),
        'versions_published', coalesce(dv.cnt, 0),
        'uploads', coalesce(du.cnt, 0)
      ) order by ds.day asc)
      from daily_series ds
      left join daily_active da on da.day = ds.day
      left join daily_new dn on dn.day = ds.day
      left join daily_trips dt on dt.day = ds.day
      left join daily_versions dv on dv.day = ds.day
      left join daily_uploads du on du.day = ds.day
    ), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;

-- ---------------------------------------------------------------------------
-- 2. User directory for /admin
-- ---------------------------------------------------------------------------
create or replace function waypack.admin_users(p_limit integer default 500)
returns jsonb
language plpgsql
security definer
set search_path = waypack, pg_catalog
as $$
declare
  v_limit integer := greatest(1, least(coalesce(p_limit, 500), 2000));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with
  touches as (
    select id as user_id, created_at as ts from waypack.profiles
    union all
    select user_id, created_at from waypack.trips
    union all
    select user_id, updated_at from waypack.trips
    union all
    select t.user_id, v.created_at from waypack.trip_versions v join waypack.trips t on t.id = v.trip_id
    union all
    select user_id, created_at from waypack.trip_previews
    union all
    select user_id, updated_at from waypack.trip_previews
    union all
    select user_id, created_at from waypack.trip_shares
    union all
    select user_id, updated_at from waypack.trip_shares
    union all
    select user_id, joined_at from waypack.trip_members
    union all
    select user_id, created_at from waypack.trip_templates
    union all
    select user_id, updated_at from waypack.trip_templates
    union all
    select reporter_id, created_at from waypack.template_reports
    union all
    select user_id, created_at from waypack.template_blocks
    union all
    select user_id, updated_at from waypack.place_bookings
    union all
    select user_id, created_at from waypack.place_price_snapshots
    union all
    select user_id, created_at from waypack.uploads
    union all
    select user_id, created_at from waypack.api_tokens
    union all
    select user_id, last_used_at from waypack.api_tokens where last_used_at is not null
    union all
    select user_id, updated_at from waypack.entitlements
    union all
    select user_id, signed_at from waypack.app_store_purchases
    union all
    select user_id, granted_at from waypack.admins
  ),
  waypack_users as (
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
      e.user_id,
      e.tier,
      case when e.source = 'manual' then 'manual' else 'stripe' end as source,
      case when e.tier = 'lifetime' then null else e.expires_at end as expires_at,
      (coalesce(e.source, 'stripe') <> 'manual') as is_paying
    from waypack.entitlements e
    where e.active = true
      and e.tier <> 'free'
      and (e.tier = 'lifetime' or e.expires_at is null or e.expires_at >= v_now)
    union all
    select
      a.user_id,
      a.tier,
      'app_store' as source,
      case when a.tier = 'lifetime' then null else a.expires_at end as expires_at,
      (a.environment = 'Production') as is_paying
    from waypack.app_store_purchases a
    where a.revoked_at is null
      and (a.tier = 'lifetime' or (a.expires_at is not null and a.expires_at > v_now))
    union all
    select
      wu.user_id,
      case when g.until is null then 'lifetime' else 'annual' end as tier,
      'grant' as source,
      g.until as expires_at,
      false as is_paying
    from waypack_users wu
    join waypack.pro_grants g on g.email = wu.email_lc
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
  trip_agg as (
    select
      user_id,
      count(*) filter (where deleted_at is null)::int as trips_total,
      count(*) filter (where deleted_at is null and (end_date is null or end_date >= (v_now at time zone 'utc')::date))::int as trips_active
    from waypack.trips
    group by user_id
  ),
  ver_agg as (
    select
      t.user_id,
      count(*)::int as versions_total,
      coalesce(sum(v.bundle_bytes), 0)::bigint as bundle_bytes
    from waypack.trip_versions v
    join waypack.trips t on t.id = v.trip_id
    group by t.user_id
  ),
  preview_agg as (
    select user_id, count(*) filter (where expires_at > v_now)::int as previews_active
    from waypack.trip_previews
    group by user_id
  ),
  share_agg as (
    select user_id, count(*) filter (where revoked_at is null)::int as shares_live
    from waypack.trip_shares
    group by user_id
  ),
  member_agg as (
    select user_id, count(*)::int as companion_trips
    from waypack.trip_members
    group by user_id
  ),
  tpl_agg as (
    select user_id, count(*) filter (where status = 'published' and moderated_at is null)::int as templates_published
    from waypack.trip_templates
    group by user_id
  ),
  booking_agg as (
    select user_id, count(*)::int as bookings_total
    from waypack.place_bookings
    group by user_id
  ),
  token_agg as (
    select
      user_id,
      count(*) filter (where revoked_at is null)::int as api_tokens_active,
      max(last_used_at) as token_last_used_at
    from waypack.api_tokens
    group by user_id
  ),
  ranked as (
    select
      wu.user_id,
      wu.email,
      (ad.user_id is not null) as is_admin,
      coalesce(bp.tier, 'free') as plan_tier,
      bp.source as plan_source,
      bp.expires_at as plan_expires_at,
      coalesce(bp.is_paying, false) as is_paying,
      wu.first_seen_at,
      wu.last_active_at,
      coalesce(ta.trips_total, 0) as trips_total,
      coalesce(ta.trips_active, 0) as trips_active,
      coalesce(va.versions_total, 0) as versions_total,
      coalesce(va.bundle_bytes, 0) as bundle_bytes,
      coalesce(pa.previews_active, 0) as previews_active,
      coalesce(sa.shares_live, 0) as shares_live,
      coalesce(ma.companion_trips, 0) as companion_trips,
      coalesce(tpa.templates_published, 0) as templates_published,
      coalesce(ba.bookings_total, 0) as bookings_total,
      coalesce(tka.api_tokens_active, 0) as api_tokens_active,
      tka.token_last_used_at
    from waypack_users wu
    left join waypack.admins ad on ad.user_id = wu.user_id
    left join best_plan bp on bp.user_id = wu.user_id
    left join trip_agg ta on ta.user_id = wu.user_id
    left join ver_agg va on va.user_id = wu.user_id
    left join preview_agg pa on pa.user_id = wu.user_id
    left join share_agg sa on sa.user_id = wu.user_id
    left join member_agg ma on ma.user_id = wu.user_id
    left join tpl_agg tpa on tpa.user_id = wu.user_id
    left join booking_agg ba on ba.user_id = wu.user_id
    left join token_agg tka on tka.user_id = wu.user_id
    order by wu.last_active_at desc nulls last, wu.first_seen_at desc
    limit v_limit
  )
  select coalesce(jsonb_agg(to_jsonb(ranked)), '[]'::jsonb)
  into v_result
  from ranked;

  return v_result;
end;
$$;

-- ---------------------------------------------------------------------------
-- 3. Single-user detail drill-down for /admin
-- ---------------------------------------------------------------------------
create or replace function waypack.admin_user_detail(p_user uuid)
returns jsonb
language plpgsql
security definer
set search_path = waypack, pg_catalog
as $$
declare
  v_now timestamptz := now();
  v_user record;
  v_admin record;
  v_ent record;
  v_grant record;
  v_plan_tier text := 'free';
  v_plan_source text := null;
  v_plan_expires timestamptz := null;
  v_best record;
begin
  select id, email, created_at, last_sign_in_at
  into v_user
  from auth.users
  where id = p_user;

  if not found then
    return null;
  end if;

  select note, granted_at into v_admin from waypack.admins where user_id = p_user;
  select tier, active, source, expires_at, stripe_customer_id, stripe_subscription_id, updated_at
  into v_ent
  from waypack.entitlements
  where user_id = p_user;

  if v_user.email is not null then
    select until, note, granted_at
    into v_grant
    from waypack.pro_grants
    where email = lower(v_user.email);
  end if;

  with candidates as (
    select
      e.tier,
      case when e.source = 'manual' then 'manual' else 'stripe' end as source,
      case when e.tier = 'lifetime' then null else e.expires_at end as expires_at
    from waypack.entitlements e
    where e.user_id = p_user
      and e.active = true
      and e.tier <> 'free'
      and (e.tier = 'lifetime' or e.expires_at is null or e.expires_at >= v_now)
    union all
    select
      a.tier,
      'app_store' as source,
      case when a.tier = 'lifetime' then null else a.expires_at end as expires_at
    from waypack.app_store_purchases a
    where a.user_id = p_user
      and a.revoked_at is null
      and (a.tier = 'lifetime' or (a.expires_at is not null and a.expires_at > v_now))
    union all
    select
      case when g.until is null then 'lifetime' else 'annual' end as tier,
      'grant' as source,
      g.until as expires_at
    from waypack.pro_grants g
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
      'is_admin', (v_admin.granted_at is not null),
      'admin_note', v_admin.note,
      'admin_granted_at', v_admin.granted_at,
      'plan_tier', v_plan_tier,
      'plan_source', v_plan_source,
      'plan_expires_at', v_plan_expires
    ),
    'entitlement', case when v_ent.tier is null then null else jsonb_build_object(
      'tier', v_ent.tier,
      'active', v_ent.active,
      'source', v_ent.source,
      'expires_at', v_ent.expires_at,
      'has_stripe_customer', (v_ent.stripe_customer_id is not null),
      'has_stripe_subscription', (v_ent.stripe_subscription_id is not null),
      'updated_at', v_ent.updated_at
    ) end,
    'app_store_purchases', coalesce((
      select jsonb_agg(jsonb_build_object(
        'product_id', a.product_id,
        'tier', a.tier,
        'environment', a.environment,
        'expires_at', a.expires_at,
        'revoked_at', a.revoked_at,
        'signed_at', a.signed_at,
        'updated_at', a.updated_at
      ) order by a.signed_at desc)
      from waypack.app_store_purchases a
      where a.user_id = p_user
    ), '[]'::jsonb),
    'pro_grant', case when v_grant.granted_at is null then null else jsonb_build_object(
      'until', v_grant.until,
      'note', v_grant.note,
      'granted_at', v_grant.granted_at
    ) end,
    'counts', jsonb_build_object(
      'trips_total', (select count(*)::int from waypack.trips where user_id = p_user and deleted_at is null),
      'trips_deleted', (select count(*)::int from waypack.trips where user_id = p_user and deleted_at is not null),
      'versions_total', (select count(*)::int from waypack.trip_versions v join waypack.trips t on t.id = v.trip_id where t.user_id = p_user),
      'bundle_bytes', (select coalesce(sum(v.bundle_bytes), 0)::bigint from waypack.trip_versions v join waypack.trips t on t.id = v.trip_id where t.user_id = p_user),
      'previews_active', (select count(*)::int from waypack.trip_previews where user_id = p_user and expires_at > v_now),
      'shares_live', (select count(*)::int from waypack.trip_shares where user_id = p_user and revoked_at is null),
      'companion_trips', (select count(*)::int from waypack.trip_members where user_id = p_user),
      'templates_total', (select count(*)::int from waypack.trip_templates where user_id = p_user),
      'bookings_total', (select count(*)::int from waypack.place_bookings where user_id = p_user),
      'price_snapshots', (select count(*)::int from waypack.place_price_snapshots where user_id = p_user),
      'uploads_total', (select count(*)::int from waypack.uploads where user_id = p_user)
    ),
    'trips', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', t.id,
        'title', t.title,
        'start_date', t.start_date,
        'end_date', t.end_date,
        'current_version', t.current_version,
        'status', t.status,
        'bundle_bytes', v.bundle_bytes,
        'updated_at', t.updated_at,
        'created_at', t.created_at
      ) order by t.updated_at desc)
      from (
        select id, title, start_date, end_date, current_version, status, updated_at, created_at
        from waypack.trips
        where user_id = p_user and deleted_at is null
        order by updated_at desc
        limit 50
      ) t
      left join waypack.trip_versions v on v.trip_id = t.id and v.version = t.current_version
    ), '[]'::jsonb),
    'templates', coalesce((
      select jsonb_agg(jsonb_build_object(
        'slug', tt.slug,
        'title', tt.title,
        'status', tt.status,
        'remix_count', tt.remix_count,
        'moderated_at', tt.moderated_at,
        'published_at', tt.published_at
      ) order by tt.updated_at desc)
      from (
        select slug, title, status, remix_count, moderated_at, published_at, updated_at
        from waypack.trip_templates
        where user_id = p_user
        order by updated_at desc
        limit 20
      ) tt
    ), '[]'::jsonb),
    'api_tokens', coalesce((
      select jsonb_agg(jsonb_build_object(
        'token_prefix', tk.token_prefix,
        'label', tk.label,
        'created_at', tk.created_at,
        'last_used_at', tk.last_used_at,
        'revoked_at', tk.revoked_at
      ) order by tk.created_at desc)
      from (
        select token_prefix, label, created_at, last_used_at, revoked_at
        from waypack.api_tokens
        where user_id = p_user
        order by created_at desc
        limit 20
      ) tk
    ), '[]'::jsonb),
    'recent_billing_events', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', e.id,
        'type', e.type,
        'received_at', e.received_at
      ) order by e.received_at desc)
      from (
        select id, type, received_at
        from waypack.billing_events
        where user_id = p_user
        order by received_at desc
        limit 10
      ) e
    ), '[]'::jsonb)
  );
end;
$$;

revoke all on function waypack.admin_overview(integer) from public;
grant execute on function waypack.admin_overview(integer) to service_role;

revoke all on function waypack.admin_users(integer) from public;
grant execute on function waypack.admin_users(integer) to service_role;

revoke all on function waypack.admin_user_detail(uuid) from public;
grant execute on function waypack.admin_user_detail(uuid) to service_role;
