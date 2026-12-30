-- Headway admin access and business-intelligence analytics (service_role only).
--
-- Who may open /admin/ (projects/headway/scripts/make_admin.sh). Keyed by auth.users.id so admin
-- privilege is bound to the immutable account id and cannot be granted or revoked from the web.
-- Only the Worker (service_role) and the manual CLI read or write this table.
create table headway.admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  note text,
  granted_at timestamptz not null default now()
);
alter table headway.admins enable row level security;
grant select, insert, update, delete on table headway.admins to service_role;

-- ---------------------------------------------------------------- admin analytics RPCs (service_role)
--
-- `auth.users` is shared across every HEJI product (supabase/README.md). Every query below defines
-- "Headway users" strictly as user_ids that have created or touched at least one row in the
-- `headway` schema, so users of other HEJI apps are never counted here.

create or replace function headway.admin_overview(p_days integer default 30)
returns jsonb
language plpgsql
stable
security definer
set search_path = headway, pg_catalog
as $$
declare
  v_days integer := greatest(7, least(coalesce(p_days, 30), 180));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with headway_touches as (
    select user_id, created_at as first_at, updated_at as last_at from headway.profiles
    union all
    select user_id, created_at, coalesce(used_at, created_at) from headway.pairing_codes
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from headway.device_tokens
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from headway.access_tokens
    union all
    select user_id, created_at, last_seen_at from headway.push_devices
    union all
    select user_id, created_at, created_at from headway.tracked_trips
    union all
    select user_id, sent_at, sent_at from headway.sent_notifications
    union all
    select user_id, created_at, created_at from headway.eta_shares
    union all
    select user_id, updated_at, updated_at from headway.activity_tokens
    union all
    select user_id, joined_at, joined_at from headway.family_members
    union all
    select user_id, updated_at, updated_at from headway.agent_access
    union all
    select user_id, created_at, created_at from headway.agent_changes
    union all
    select user_id, signed_at, updated_at from headway.purchases
    union all
    select user_id, created_at, created_at from headway.billing_customers
    union all
    select user_id, granted_at, granted_at from headway.admins
  ),
  headway_users as (
    select
      user_id,
      min(first_at) as first_seen_at,
      max(last_at) as last_active_at
    from headway_touches
    where user_id is not null
    group by user_id
  ),
  active_prod_purchases as (
    select distinct on (user_id)
      user_id, source, tier, expires_at
    from headway.purchases
    where environment = 'production'
      and revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id,
      case when tier = 'lifetime' then 2 else 1 end desc,
      expires_at desc nulls last
  ),
  active_sandbox_purchases as (
    select distinct user_id
    from headway.purchases
    where environment <> 'production'
      and revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
  ),
  ever_prod_buyers as (
    select distinct user_id
    from headway.purchases
    where environment = 'production'
  ),
  day_slots as (
    select ((v_now at time zone 'UTC')::date - n) as d
    from generate_series(v_days - 1, 0, -1) as n
  ),
  daily_active as (
    select d, count(distinct user_id)::bigint as active_users
    from (
      select (sent_at at time zone 'UTC')::date as d, user_id
      from headway.sent_notifications
      where sent_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (last_seen_at at time zone 'UTC')::date as d, user_id
      from headway.push_devices
      where last_seen_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (last_used_at at time zone 'UTC')::date as d, user_id
      from headway.device_tokens
      where last_used_at is not null and last_used_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (last_used_at at time zone 'UTC')::date as d, user_id
      from headway.access_tokens
      where last_used_at is not null and last_used_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (updated_at at time zone 'UTC')::date as d, user_id
      from headway.profiles
      where updated_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (created_at at time zone 'UTC')::date as d, user_id
      from headway.eta_shares
      where created_at >= (v_now - make_interval(days => v_days + 1))
    ) s
    group by d
  ),
  daily_new_users as (
    select (first_seen_at at time zone 'UTC')::date as d, count(*)::bigint as new_users
    from headway_users
    where first_seen_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_notifs as (
    select (sent_at at time zone 'UTC')::date as d, count(*)::bigint as notifications
    from headway.sent_notifications
    where sent_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_shares as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as eta_shares
    from headway.eta_shares
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_agent_changes as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as agent_changes
    from headway.agent_changes
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_series as (
    select
      to_char(s.d, 'YYYY-MM-DD') as date,
      coalesce(da.active_users, 0) as active_users,
      coalesce(dn.new_users, 0) as new_users,
      coalesce(df.notifications, 0) as notifications,
      coalesce(ds.eta_shares, 0) as eta_shares,
      coalesce(dc.agent_changes, 0) as agent_changes
    from day_slots s
    left join daily_active da on da.d = s.d
    left join daily_new_users dn on dn.d = s.d
    left join daily_notifs df on df.d = s.d
    left join daily_shares ds on ds.d = s.d
    left join daily_agent_changes dc on dc.d = s.d
    order by s.d
  ),
  corridors as (
    select
      pair,
      count(*)::bigint as riders
    from (
      select
        (settings->'morning'->>'from') || ' -> ' || (settings->'morning'->>'to') as pair
      from headway.profiles
      where settings->'morning'->>'from' is not null and settings->'morning'->>'to' is not null
    ) x
    group by pair
    order by riders desc, pair asc
    limit 10
  ),
  recent_billing as (
    select
      be.id,
      be.type,
      be.user_id,
      u.email,
      be.received_at
    from headway.billing_events be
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
    from headway.pro_grants pg
    order by pg.granted_at desc
  ),
  glasses_or_agent_users as (
    select distinct user_id from headway.device_tokens
    union
    select distinct user_id from headway.access_tokens
  )
  select jsonb_build_object(
    'generated_at', v_now,
    'window_days', v_days,
    'users', jsonb_build_object(
      'total', (select count(*)::bigint from headway_users),
      'dau', (select count(*)::bigint from headway_users where last_active_at >= v_now - interval '24 hours'),
      'wau', (select count(*)::bigint from headway_users where last_active_at >= v_now - interval '7 days'),
      'mau', (select count(*)::bigint from headway_users where last_active_at >= v_now - interval '30 days'),
      'new_7d', (select count(*)::bigint from headway_users where first_seen_at >= v_now - interval '7 days'),
      'new_prev_7d', (select count(*)::bigint from headway_users where first_seen_at >= v_now - interval '14 days' and first_seen_at < v_now - interval '7 days'),
      'new_30d', (select count(*)::bigint from headway_users where first_seen_at >= v_now - interval '30 days'),
      'new_prev_30d', (select count(*)::bigint from headway_users where first_seen_at >= v_now - interval '60 days' and first_seen_at < v_now - interval '30 days'),
      'admins', (select count(*)::bigint from headway.admins)
    ),
    'monetization', jsonb_build_object(
      'paying_pro', (select count(*)::bigint from active_prod_purchases),
      'stripe_annual', (select count(*)::bigint from active_prod_purchases where source = 'stripe' and tier = 'annual'),
      'stripe_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'stripe' and tier = 'lifetime'),
      'app_store_annual', (select count(*)::bigint from active_prod_purchases where source = 'app_store' and tier = 'annual'),
      'app_store_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'app_store' and tier = 'lifetime'),
      'play_annual', (select count(*)::bigint from active_prod_purchases where source = 'play' and tier = 'annual'),
      'play_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'play' and tier = 'lifetime'),
      'active_grants', (select count(*)::bigint from headway.pro_grants where until is null or until > v_now),
      'lapsed_paid', (select count(*)::bigint from ever_prod_buyers b where not exists (select 1 from active_prod_purchases a where a.user_id = b.user_id)),
      'sandbox_active', (select count(*)::bigint from active_sandbox_purchases),
      'billing_customers', (select count(*)::bigint from headway.billing_customers)
    ),
    'surfaces', jsonb_build_object(
      'profiles_total', (select count(*)::bigint from headway.profiles),
      'users_with_glasses', (select count(distinct user_id)::bigint from headway.device_tokens),
      'glasses_total', (select count(*)::bigint from headway.device_tokens),
      'glasses_active_30d', (select count(*)::bigint from headway.device_tokens where last_used_at >= v_now - interval '30 days'),
      'users_with_push', (select count(distinct user_id)::bigint from headway.push_devices),
      'push_ios_prod', (select count(*)::bigint from headway.push_devices where apns_token is not null and environment = 'production'),
      'push_ios_sandbox', (select count(*)::bigint from headway.push_devices where apns_token is not null and environment = 'sandbox'),
      'push_android', (select count(*)::bigint from headway.push_devices where fcm_token is not null),
      'users_with_tokens', (select count(distinct user_id)::bigint from headway.access_tokens),
      'tokens_total', (select count(*)::bigint from headway.access_tokens),
      'tokens_active_30d', (select count(*)::bigint from headway.access_tokens where last_used_at >= v_now - interval '30 days'),
      'activity_tokens_total', (select count(*)::bigint from headway.activity_tokens),
      'users_with_live_activities', (select count(distinct user_id)::bigint from headway.activity_tokens)
    ),
    'engagement', jsonb_build_object(
      'tracked_trips_now', (select count(*)::bigint from headway.tracked_trips),
      'notifications_window', (select count(*)::bigint from headway.sent_notifications where sent_at >= v_now - make_interval(days => v_days)),
      'notifications_24h', (select count(*)::bigint from headway.sent_notifications where sent_at >= v_now - interval '24 hours'),
      'notifications_total', (select count(*)::bigint from headway.sent_notifications),
      'eta_shares_total', (select count(*)::bigint from headway.eta_shares),
      'eta_shares_active', (select count(*)::bigint from headway.eta_shares where revoked_at is null and expires_at > v_now),
      'family_groups', (select count(*)::bigint from headway.family_groups),
      'family_members', (select count(*)::bigint from headway.family_members),
      'family_invites_pending', (select count(*)::bigint from headway.family_invites where expires_at > v_now),
      'agent_edit_enabled', (select count(*)::bigint from headway.agent_access where edit_settings),
      'agent_changes_total', (select count(*)::bigint from headway.agent_changes),
      'agent_changes_undone', (select count(*)::bigint from headway.agent_changes where undone_at is not null),
      'pairing_codes_used', (select count(*)::bigint from headway.pairing_codes where used_at is not null)
    ),
    'funnel', jsonb_build_object(
      'total_users', (select count(*)::bigint from headway_users),
      'configured_commute', (select count(*)::bigint from headway.profiles),
      'enabled_push', (select count(distinct user_id)::bigint from headway.push_devices),
      'paired_glasses_or_agent', (select count(*)::bigint from glasses_or_agent_users),
      'paying_pro', (select count(*)::bigint from active_prod_purchases)
    ),
    'realtime_row', (
      select jsonb_build_object('fetched_at', fetched_at, 'error', error)
      from headway.realtime where id = 1
    ),
    'top_corridors', coalesce((select jsonb_agg(to_jsonb(c)) from corridors c), '[]'::jsonb),
    'daily_series', coalesce((select jsonb_agg(to_jsonb(d) order by d.date) from daily_series d), '[]'::jsonb),
    'recent_billing_events', coalesce((select jsonb_agg(to_jsonb(b)) from recent_billing b), '[]'::jsonb),
    'pro_grants', coalesce((select jsonb_agg(to_jsonb(g)) from grants_list g), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function headway.admin_overview(integer) from public, anon, authenticated;
grant execute on function headway.admin_overview(integer) to service_role;

create or replace function headway.admin_users(p_limit integer default 500)
returns jsonb
language plpgsql
stable
security definer
set search_path = headway, pg_catalog
as $$
declare
  v_limit integer := greatest(1, least(coalesce(p_limit, 500), 2000));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with headway_touches as (
    select user_id, created_at as first_at, updated_at as last_at from headway.profiles
    union all
    select user_id, created_at, coalesce(used_at, created_at) from headway.pairing_codes
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from headway.device_tokens
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from headway.access_tokens
    union all
    select user_id, created_at, last_seen_at from headway.push_devices
    union all
    select user_id, created_at, created_at from headway.tracked_trips
    union all
    select user_id, sent_at, sent_at from headway.sent_notifications
    union all
    select user_id, created_at, created_at from headway.eta_shares
    union all
    select user_id, updated_at, updated_at from headway.activity_tokens
    union all
    select user_id, joined_at, joined_at from headway.family_members
    union all
    select user_id, updated_at, updated_at from headway.agent_access
    union all
    select user_id, created_at, created_at from headway.agent_changes
    union all
    select user_id, signed_at, updated_at from headway.purchases
    union all
    select user_id, created_at, created_at from headway.billing_customers
    union all
    select user_id, granted_at, granted_at from headway.admins
  ),
  headway_users as (
    select user_id, min(first_at) as first_seen_at, max(last_at) as last_active_at
    from headway_touches
    where user_id is not null
    group by user_id
  ),
  glasses_stats as (
    select user_id, count(*)::bigint as glasses_count, max(last_used_at) as last_glasses_at
    from headway.device_tokens group by user_id
  ),
  token_stats as (
    select user_id, count(*)::bigint as tokens_count, max(last_used_at) as last_token_at
    from headway.access_tokens group by user_id
  ),
  push_stats as (
    select
      user_id,
      count(*) filter (where apns_token is not null)::bigint as ios_devices,
      count(*) filter (where fcm_token is not null)::bigint as android_devices
    from headway.push_devices group by user_id
  ),
  notif_stats as (
    select
      user_id,
      count(*) filter (where sent_at >= v_now - interval '30 days')::bigint as notifs_30d,
      count(*)::bigint as notifs_total
    from headway.sent_notifications group by user_id
  ),
  eta_stats as (
    select user_id, count(*)::bigint as eta_shares_count
    from headway.eta_shares group by user_id
  ),
  act_stats as (
    select user_id, count(*)::bigint as live_activities_count
    from headway.activity_tokens group by user_id
  ),
  best_purchase as (
    select distinct on (user_id)
      user_id, source, tier, environment, expires_at
    from headway.purchases
    where revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id,
      case when environment = 'production' then 2 else 1 end desc,
      case when tier = 'lifetime' then 2 else 1 end desc,
      expires_at desc nulls last
  ),
  ever_purchase as (
    select distinct user_id from headway.purchases
  ),
  rows as (
    select
      hu.user_id,
      u.email,
      coalesce(u.raw_app_meta_data->>'provider', 'unknown') as provider,
      u.created_at as auth_created_at,
      u.last_sign_in_at,
      hu.first_seen_at,
      hu.last_active_at,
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
      (p.user_id is not null) as has_profile,
      case
        when p.settings->'morning'->>'from' is not null and p.settings->'morning'->>'to' is not null
        then (p.settings->'morning'->>'from') || ' -> ' || (p.settings->'morning'->>'to')
        else null
      end as commute_corridor,
      (tt.user_id is not null) as tracking_now,
      coalesce(gs.glasses_count, 0) as glasses_count,
      coalesce(ps.ios_devices, 0) as ios_devices,
      coalesce(ps.android_devices, 0) as android_devices,
      coalesce(ts.tokens_count, 0) as tokens_count,
      coalesce(ac.live_activities_count, 0) as live_activities_count,
      coalesce(ns.notifs_30d, 0) as notifs_30d,
      coalesce(ns.notifs_total, 0) as notifs_total,
      coalesce(es.eta_shares_count, 0) as eta_shares_count,
      (fm.user_id is not null) as in_family,
      coalesce(aa.edit_settings, false) as agent_edit_enabled
    from headway_users hu
    left join auth.users u on u.id = hu.user_id
    left join headway.admins adm on adm.user_id = hu.user_id
    left join headway.profiles p on p.user_id = hu.user_id
    left join headway.tracked_trips tt on tt.user_id = hu.user_id
    left join glasses_stats gs on gs.user_id = hu.user_id
    left join push_stats ps on ps.user_id = hu.user_id
    left join token_stats ts on ts.user_id = hu.user_id
    left join act_stats ac on ac.user_id = hu.user_id
    left join notif_stats ns on ns.user_id = hu.user_id
    left join eta_stats es on es.user_id = hu.user_id
    left join headway.family_members fm on fm.user_id = hu.user_id
    left join headway.agent_access aa on aa.user_id = hu.user_id
    left join best_purchase bp on bp.user_id = hu.user_id
    left join ever_purchase ep on ep.user_id = hu.user_id
    left join headway.pro_grants pg on u.email is not null and pg.email = lower(u.email)
    order by hu.last_active_at desc
    limit v_limit
  )
  select jsonb_build_object(
    'total', (select count(*)::bigint from headway_users),
    'users', coalesce((select jsonb_agg(to_jsonb(r)) from rows r), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function headway.admin_users(integer) from public, anon, authenticated;
grant execute on function headway.admin_users(integer) to service_role;

-- Returns detailed usage, commute config, devices, and billing for one Headway user.
-- Never returns token hashes, APNs/FCM tokens, or ActivityKit tokens.
create or replace function headway.admin_user_detail(p_user uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = headway, pg_catalog
as $$
declare
  v_email text;
  v_result jsonb;
begin
  select email into v_email from auth.users where id = p_user;

  select jsonb_build_object(
    'user', (
      select jsonb_build_object(
        'user_id', u.id,
        'email', u.email,
        'provider', coalesce(u.raw_app_meta_data->>'provider', 'unknown'),
        'created_at', u.created_at,
        'last_sign_in_at', u.last_sign_in_at,
        'is_admin', exists(select 1 from headway.admins adm where adm.user_id = u.id)
      )
      from auth.users u where u.id = p_user
    ),
    'profile', (
      select jsonb_build_object(
        'morning_from', settings->'morning'->>'from',
        'morning_to', settings->'morning'->>'to',
        'morning_usual', settings->'morning'->>'usual',
        'evening_from', settings->'evening'->>'from',
        'evening_to', settings->'evening'->>'to',
        'evening_usual', settings->'evening'->>'usual',
        'days', settings->'days',
        'updated_at', updated_at
      )
      from headway.profiles where user_id = p_user
    ),
    'tracked_trip', (
      select jsonb_build_object(
        'trip_id', trip_id, 'service_date', service_date,
        'from_station', from_station, 'to_station', to_station, 'created_at', created_at
      )
      from headway.tracked_trips where user_id = p_user
    ),
    'family', (
      select jsonb_build_object(
        'group_name', fg.name, 'role', fm.role, 'display_name', fm.display_name, 'joined_at', fm.joined_at
      )
      from headway.family_members fm
      join headway.family_groups fg on fg.id = fm.group_id
      where fm.user_id = p_user
    ),
    'purchases', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', id, 'source', source, 'product', product, 'tier', tier,
        'environment', environment, 'expires_at', expires_at,
        'revoked_at', revoked_at, 'signed_at', signed_at, 'updated_at', updated_at
      ) order by updated_at desc)
      from headway.purchases where user_id = p_user
    ), '[]'::jsonb),
    'grant', (
      select jsonb_build_object('email', email, 'until', until, 'note', note, 'granted_at', granted_at)
      from headway.pro_grants
      where v_email is not null and email = lower(v_email)
    ),
    'glasses', coalesce((
      select jsonb_agg(jsonb_build_object('id', id, 'label', label, 'created_at', created_at, 'last_used_at', last_used_at) order by created_at desc)
      from headway.device_tokens where user_id = p_user
    ), '[]'::jsonb),
    'push_devices', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', id,
        'platform', case when fcm_token is not null then 'android' else 'ios' end,
        'environment', environment,
        'label', label,
        'created_at', created_at,
        'last_seen_at', last_seen_at
      ) order by last_seen_at desc)
      from headway.push_devices where user_id = p_user
    ), '[]'::jsonb),
    'tokens', coalesce((
      select jsonb_agg(jsonb_build_object('id', id, 'name', name, 'created_at', created_at, 'last_used_at', last_used_at) order by created_at desc)
      from headway.access_tokens where user_id = p_user
    ), '[]'::jsonb),
    'recent_notifications', coalesce((
      select jsonb_agg(jsonb_build_object('key', key, 'sent_at', sent_at) order by sent_at desc)
      from (select key, sent_at from headway.sent_notifications where user_id = p_user order by sent_at desc limit 20) n
    ), '[]'::jsonb),
    'agent_changes', coalesce((
      select jsonb_agg(jsonb_build_object('client', client, 'summary', summary, 'created_at', created_at, 'undone_at', undone_at) order by created_at desc)
      from (select client, summary, created_at, undone_at from headway.agent_changes where user_id = p_user order by created_at desc limit 15) c
    ), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function headway.admin_user_detail(uuid) from public, anon, authenticated;
grant execute on function headway.admin_user_detail(uuid) to service_role;
