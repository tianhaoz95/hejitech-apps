-- G2 Digest admin access and business-intelligence analytics (service_role only).
--
-- Who may open /admin/ (projects/g2digest/scripts/make_admin.sh). Keyed by auth.users.id so admin
-- privilege is bound to the immutable account id and cannot be granted or revoked from the web.
-- Only the Worker (service_role) and the manual CLI read or write this table.
create table g2digest.admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  note text,
  granted_at timestamptz not null default now()
);
alter table g2digest.admins enable row level security;
grant select, insert, update, delete on table g2digest.admins to service_role;

-- ---------------------------------------------------------------- admin analytics RPCs (service_role)
--
-- `auth.users` is shared across every HEJI product (supabase/README.md). Every query below defines
-- "G2 Digest users" strictly as user_ids that have created or touched at least one row in the
-- `g2digest` schema, so users of other HEJI apps are never counted here.

create or replace function g2digest.admin_overview(p_days integer default 30)
returns jsonb
language plpgsql
stable
security definer
set search_path = g2digest, pg_catalog
as $$
declare
  v_days integer := greatest(7, least(coalesce(p_days, 30), 180));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with digest_touches as (
    select user_id, created_at as first_at, updated_at as last_at from g2digest.profiles
    union all
    select user_id, updated_at, updated_at from g2digest.briefs
    union all
    select user_id, created_at, coalesce(used_at, created_at) from g2digest.pairing_codes
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from g2digest.device_tokens
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from g2digest.access_tokens
    union all
    select user_id, published_at, published_at from g2digest.editions
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from g2digest.push_devices
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from g2digest.fcm_devices
    union all
    select user_id, created_at, created_at from g2digest.bookmarks
    union all
    select user_id, created_at, created_at from g2digest.reader_signals
    union all
    select user_id, created_at, created_at from g2digest.build_runs
    union all
    select user_id, created_at, created_at from g2digest.edition_shares
    union all
    select user_id, updated_at, updated_at from g2digest.audio_meta
    union all
    select user_id, signed_at, updated_at from g2digest.purchases
    union all
    select user_id, created_at, created_at from g2digest.billing_customers
    union all
    select user_id, granted_at, granted_at from g2digest.admins
  ),
  digest_users as (
    select
      user_id,
      min(first_at) as first_seen_at,
      max(last_at) as last_active_at
    from digest_touches
    where user_id is not null
    group by user_id
  ),
  active_prod_purchases as (
    select distinct on (user_id)
      user_id, source, tier, expires_at
    from g2digest.purchases
    where environment = 'production'
      and revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id,
      case when tier = 'lifetime' then 2 else 1 end desc,
      expires_at desc nulls last
  ),
  active_sandbox_purchases as (
    select distinct user_id
    from g2digest.purchases
    where environment <> 'production'
      and revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
  ),
  ever_prod_buyers as (
    select distinct user_id
    from g2digest.purchases
    where environment = 'production'
  ),
  day_slots as (
    select ((v_now at time zone 'UTC')::date - n) as d
    from generate_series(v_days - 1, 0, -1) as n
  ),
  daily_active as (
    select d, count(distinct user_id)::bigint as active_users
    from (
      select (published_at at time zone 'UTC')::date as d, user_id
      from g2digest.editions
      where published_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (created_at at time zone 'UTC')::date as d, user_id
      from g2digest.build_runs
      where created_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (created_at at time zone 'UTC')::date as d, user_id
      from g2digest.reader_signals
      where created_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (last_used_at at time zone 'UTC')::date as d, user_id
      from g2digest.device_tokens
      where last_used_at is not null and last_used_at >= (v_now - make_interval(days => v_days + 1))
      union
      select (last_used_at at time zone 'UTC')::date as d, user_id
      from g2digest.access_tokens
      where last_used_at is not null and last_used_at >= (v_now - make_interval(days => v_days + 1))
    ) s
    group by d
  ),
  daily_new_users as (
    select (first_seen_at at time zone 'UTC')::date as d, count(*)::bigint as new_users
    from digest_users
    where first_seen_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_editions as (
    select (published_at at time zone 'UTC')::date as d, count(*)::bigint as editions
    from g2digest.editions
    where published_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_builds as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as build_runs
    from g2digest.build_runs
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_signals as (
    select (created_at at time zone 'UTC')::date as d, count(*)::bigint as signals
    from g2digest.reader_signals
    where created_at >= (v_now - make_interval(days => v_days + 1))
    group by 1
  ),
  daily_series as (
    select
      to_char(s.d, 'YYYY-MM-DD') as date,
      coalesce(da.active_users, 0) as active_users,
      coalesce(dn.new_users, 0) as new_users,
      coalesce(de.editions, 0) as editions,
      coalesce(db.build_runs, 0) as build_runs,
      coalesce(ds.signals, 0) as signals
    from day_slots s
    left join daily_active da on da.d = s.d
    left join daily_new_users dn on dn.d = s.d
    left join daily_editions de on de.d = s.d
    left join daily_builds db on db.d = s.d
    left join daily_signals ds on ds.d = s.d
    order by s.d
  ),
  build_agents as (
    select
      coalesce(nullif(trim(agent_name), ''), 'Unknown') as agent,
      count(*) filter (where created_at >= v_now - make_interval(days => v_days))::bigint as runs_window,
      count(*) filter (where status = 'ok')::bigint as ok_total,
      count(*) filter (where status = 'error')::bigint as error_total,
      count(distinct user_id)::bigint as unique_users
    from g2digest.build_runs
    group by 1
    order by runs_window desc, ok_total desc
    limit 12
  ),
  signal_mix as (
    select
      signal,
      count(*) filter (where created_at >= v_now - make_interval(days => v_days))::bigint as count_window,
      count(*)::bigint as count_total
    from g2digest.reader_signals
    group by signal
    order by count_total desc
  ),
  languages as (
    select language, count(*)::bigint as users
    from g2digest.profiles
    group by language
    order by users desc
    limit 10
  ),
  guide_versions as (
    select guide_version, count(*)::bigint as editions
    from g2digest.editions
    group by guide_version
    order by editions desc
    limit 8
  ),
  failed_builds as (
    select
      br.id,
      br.user_id,
      u.email,
      br.action,
      br.edition_date,
      br.error_count,
      br.agent_name,
      br.errors->0 as first_error,
      br.created_at
    from g2digest.build_runs br
    left join auth.users u on u.id = br.user_id
    where br.status = 'error'
    order by br.created_at desc
    limit 15
  ),
  top_storage as (
    select
      am.user_id,
      u.email,
      count(*)::bigint as audio_files,
      coalesce(sum(am.bytes), 0)::bigint as audio_bytes,
      (select count(*)::bigint from g2digest.editions e where e.user_id = am.user_id) as editions_count
    from g2digest.audio_meta am
    left join auth.users u on u.id = am.user_id
    group by am.user_id, u.email
    order by audio_bytes desc
    limit 10
  ),
  recent_billing as (
    select
      be.id,
      be.type,
      be.user_id,
      u.email,
      be.received_at
    from g2digest.billing_events be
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
    from g2digest.pro_grants pg
    order by pg.granted_at desc
  ),
  paired_users as (
    select distinct user_id from g2digest.device_tokens where revoked_at is null
    union
    select distinct user_id from g2digest.push_devices
    union
    select distinct user_id from g2digest.fcm_devices
  )
  select jsonb_build_object(
    'generated_at', v_now,
    'window_days', v_days,
    'users', jsonb_build_object(
      'total', (select count(*)::bigint from digest_users),
      'dau', (select count(*)::bigint from digest_users where last_active_at >= v_now - interval '24 hours'),
      'wau', (select count(*)::bigint from digest_users where last_active_at >= v_now - interval '7 days'),
      'mau', (select count(*)::bigint from digest_users where last_active_at >= v_now - interval '30 days'),
      'new_7d', (select count(*)::bigint from digest_users where first_seen_at >= v_now - interval '7 days'),
      'new_prev_7d', (select count(*)::bigint from digest_users where first_seen_at >= v_now - interval '14 days' and first_seen_at < v_now - interval '7 days'),
      'new_30d', (select count(*)::bigint from digest_users where first_seen_at >= v_now - interval '30 days'),
      'new_prev_30d', (select count(*)::bigint from digest_users where first_seen_at >= v_now - interval '60 days' and first_seen_at < v_now - interval '30 days'),
      'admins', (select count(*)::bigint from g2digest.admins)
    ),
    'monetization', jsonb_build_object(
      'paying_pro', (select count(*)::bigint from active_prod_purchases),
      'stripe_annual', (select count(*)::bigint from active_prod_purchases where source = 'stripe' and tier = 'annual'),
      'stripe_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'stripe' and tier = 'lifetime'),
      'app_store_annual', (select count(*)::bigint from active_prod_purchases where source = 'app_store' and tier = 'annual'),
      'app_store_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'app_store' and tier = 'lifetime'),
      'play_annual', (select count(*)::bigint from active_prod_purchases where source = 'play' and tier = 'annual'),
      'play_lifetime', (select count(*)::bigint from active_prod_purchases where source = 'play' and tier = 'lifetime'),
      'active_grants', (select count(*)::bigint from g2digest.pro_grants where until is null or until > v_now),
      'lapsed_paid', (select count(*)::bigint from ever_prod_buyers b where not exists (select 1 from active_prod_purchases a where a.user_id = b.user_id)),
      'sandbox_active', (select count(*)::bigint from active_sandbox_purchases),
      'billing_customers', (select count(*)::bigint from g2digest.billing_customers)
    ),
    'content', jsonb_build_object(
      'editions_total', (select count(*)::bigint from g2digest.editions),
      'editions_window', (select count(*)::bigint from g2digest.editions where published_at >= v_now - make_interval(days => v_days)),
      'editions_published', (select count(*)::bigint from g2digest.editions where status = 'published'),
      'editions_draft', (select count(*)::bigint from g2digest.editions where status = 'draft'),
      'editions_scheduled', (select count(*)::bigint from g2digest.editions where status = 'scheduled'),
      'cards_total', (select count(*)::bigint from g2digest.cards),
      'audio_sec_total', coalesce((select sum(total_audio_sec)::numeric from g2digest.editions), 0),
      'briefs_total', (select count(*)::bigint from g2digest.briefs),
      'bookmarks_total', (select count(*)::bigint from g2digest.bookmarks),
      'shares_total', (select count(*)::bigint from g2digest.edition_shares),
      'shares_active', (select count(*)::bigint from g2digest.edition_shares where revoked_at is null and (expires_at is null or expires_at > v_now)),
      'signals_total', (select count(*)::bigint from g2digest.reader_signals),
      'signals_window', (select count(*)::bigint from g2digest.reader_signals where created_at >= v_now - make_interval(days => v_days))
    ),
    'pipeline', jsonb_build_object(
      'runs_total', (select count(*)::bigint from g2digest.build_runs),
      'runs_window', (select count(*)::bigint from g2digest.build_runs where created_at >= v_now - make_interval(days => v_days)),
      'runs_ok', (select count(*)::bigint from g2digest.build_runs where status = 'ok'),
      'runs_error', (select count(*)::bigint from g2digest.build_runs where status = 'error'),
      'runs_window_ok', (select count(*)::bigint from g2digest.build_runs where status = 'ok' and created_at >= v_now - make_interval(days => v_days)),
      'runs_window_error', (select count(*)::bigint from g2digest.build_runs where status = 'error' and created_at >= v_now - make_interval(days => v_days)),
      'publish_runs', (select count(*)::bigint from g2digest.build_runs where action = 'publish'),
      'validate_runs', (select count(*)::bigint from g2digest.build_runs where action = 'validate')
    ),
    'storage', jsonb_build_object(
      'audio_bytes', coalesce((select sum(bytes)::bigint from g2digest.audio_meta), 0),
      'audio_files', (select count(*)::bigint from g2digest.audio_meta),
      'users_with_audio', (select count(distinct user_id)::bigint from g2digest.audio_meta)
    ),
    'surfaces', jsonb_build_object(
      'users_with_glasses', (select count(distinct user_id)::bigint from g2digest.device_tokens where kind = 'glasses' and revoked_at is null),
      'glasses_total', (select count(*)::bigint from g2digest.device_tokens where kind = 'glasses' and revoked_at is null),
      'glasses_active_30d', (select count(*)::bigint from g2digest.device_tokens where kind = 'glasses' and revoked_at is null and last_used_at >= v_now - interval '30 days'),
      'feeds_total', (select count(*)::bigint from g2digest.device_tokens where kind = 'feed' and revoked_at is null),
      'feeds_active_30d', (select count(*)::bigint from g2digest.device_tokens where kind = 'feed' and revoked_at is null and last_used_at >= v_now - interval '30 days'),
      'users_with_tokens', (select count(distinct user_id)::bigint from g2digest.access_tokens where revoked_at is null),
      'tokens_total', (select count(*)::bigint from g2digest.access_tokens where revoked_at is null),
      'tokens_active_30d', (select count(*)::bigint from g2digest.access_tokens where revoked_at is null and last_used_at >= v_now - interval '30 days'),
      'push_ios_prod', (select count(*)::bigint from g2digest.push_devices where environment = 'production'),
      'push_ios_sandbox', (select count(*)::bigint from g2digest.push_devices where environment = 'sandbox'),
      'push_android', (select count(*)::bigint from g2digest.fcm_devices)
    ),
    'funnel', jsonb_build_object(
      'total_users', (select count(*)::bigint from digest_users),
      'configured_brief', (select count(*)::bigint from g2digest.briefs),
      'published_edition', (select count(distinct user_id)::bigint from g2digest.editions),
      'paired_surface', (select count(*)::bigint from paired_users),
      'paying_pro', (select count(*)::bigint from active_prod_purchases)
    ),
    'daily_series', coalesce((select jsonb_agg(to_jsonb(d) order by d.date) from daily_series d), '[]'::jsonb),
    'build_agents', coalesce((select jsonb_agg(to_jsonb(a)) from build_agents a), '[]'::jsonb),
    'signal_mix', coalesce((select jsonb_agg(to_jsonb(s)) from signal_mix s), '[]'::jsonb),
    'languages', coalesce((select jsonb_agg(to_jsonb(l)) from languages l), '[]'::jsonb),
    'guide_versions', coalesce((select jsonb_agg(to_jsonb(g)) from guide_versions g), '[]'::jsonb),
    'failed_builds', coalesce((select jsonb_agg(to_jsonb(f)) from failed_builds f), '[]'::jsonb),
    'top_storage', coalesce((select jsonb_agg(to_jsonb(t)) from top_storage t), '[]'::jsonb),
    'recent_billing_events', coalesce((select jsonb_agg(to_jsonb(b)) from recent_billing b), '[]'::jsonb),
    'pro_grants', coalesce((select jsonb_agg(to_jsonb(g)) from grants_list g), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function g2digest.admin_overview(integer) from public, anon, authenticated;
grant execute on function g2digest.admin_overview(integer) to service_role;

create or replace function g2digest.admin_users(p_limit integer default 500)
returns jsonb
language plpgsql
stable
security definer
set search_path = g2digest, pg_catalog
as $$
declare
  v_limit integer := greatest(1, least(coalesce(p_limit, 500), 2000));
  v_now timestamptz := now();
  v_result jsonb;
begin
  with digest_touches as (
    select user_id, created_at as first_at, updated_at as last_at from g2digest.profiles
    union all
    select user_id, updated_at, updated_at from g2digest.briefs
    union all
    select user_id, created_at, coalesce(used_at, created_at) from g2digest.pairing_codes
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from g2digest.device_tokens
    union all
    select user_id, created_at, coalesce(last_used_at, created_at) from g2digest.access_tokens
    union all
    select user_id, published_at, published_at from g2digest.editions
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from g2digest.push_devices
    union all
    select user_id, created_at, coalesce(last_sent_at, created_at) from g2digest.fcm_devices
    union all
    select user_id, created_at, created_at from g2digest.bookmarks
    union all
    select user_id, created_at, created_at from g2digest.reader_signals
    union all
    select user_id, created_at, created_at from g2digest.build_runs
    union all
    select user_id, created_at, created_at from g2digest.edition_shares
    union all
    select user_id, updated_at, updated_at from g2digest.audio_meta
    union all
    select user_id, signed_at, updated_at from g2digest.purchases
    union all
    select user_id, created_at, created_at from g2digest.billing_customers
    union all
    select user_id, granted_at, granted_at from g2digest.admins
  ),
  digest_users as (
    select user_id, min(first_at) as first_seen_at, max(last_at) as last_active_at
    from digest_touches
    where user_id is not null
    group by user_id
  ),
  edition_stats as (
    select
      user_id,
      count(*)::bigint as editions_total,
      count(*) filter (where published_at >= v_now - interval '30 days')::bigint as editions_30d,
      coalesce(sum(total_cards), 0)::bigint as cards_total,
      coalesce(sum(total_audio_sec), 0)::numeric as audio_sec_total,
      max(published_at) as last_edition_at
    from g2digest.editions group by user_id
  ),
  audio_stats as (
    select user_id, coalesce(sum(bytes), 0)::bigint as audio_bytes, count(*)::bigint as audio_files
    from g2digest.audio_meta group by user_id
  ),
  build_stats as (
    select
      user_id,
      count(*) filter (where created_at >= v_now - interval '30 days')::bigint as builds_30d,
      count(*) filter (where status = 'error' and created_at >= v_now - interval '30 days')::bigint as build_errors_30d
    from g2digest.build_runs group by user_id
  ),
  signal_stats as (
    select user_id, count(*)::bigint as signals_30d
    from g2digest.reader_signals
    where created_at >= v_now - interval '30 days'
    group by user_id
  ),
  bookmark_stats as (
    select user_id, count(*)::bigint as bookmarks_count
    from g2digest.bookmarks group by user_id
  ),
  device_stats as (
    select
      user_id,
      count(*) filter (where kind = 'glasses' and revoked_at is null)::bigint as glasses_count,
      count(*) filter (where kind = 'feed' and revoked_at is null)::bigint as feeds_count
    from g2digest.device_tokens group by user_id
  ),
  token_stats as (
    select user_id, count(*) filter (where revoked_at is null)::bigint as tokens_count
    from g2digest.access_tokens group by user_id
  ),
  ios_push as (
    select user_id, count(*)::bigint as ios_devices from g2digest.push_devices group by user_id
  ),
  android_push as (
    select user_id, count(*)::bigint as android_devices from g2digest.fcm_devices group by user_id
  ),
  best_purchase as (
    select distinct on (user_id)
      user_id, source, tier, environment, expires_at
    from g2digest.purchases
    where revoked_at is null
      and (tier = 'lifetime' or (expires_at is not null and expires_at > v_now))
    order by user_id,
      case when environment = 'production' then 2 else 1 end desc,
      case when tier = 'lifetime' then 2 else 1 end desc,
      expires_at desc nulls last
  ),
  ever_purchase as (
    select distinct user_id from g2digest.purchases
  ),
  rows as (
    select
      du.user_id,
      u.email,
      coalesce(u.raw_app_meta_data->>'provider', 'unknown') as provider,
      u.created_at as auth_created_at,
      u.last_sign_in_at,
      du.first_seen_at,
      du.last_active_at,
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
      coalesce(p.language, 'en') as language,
      b.brief_version,
      coalesce(es.editions_total, 0) as editions_total,
      coalesce(es.editions_30d, 0) as editions_30d,
      coalesce(es.cards_total, 0) as cards_total,
      coalesce(es.audio_sec_total, 0) as audio_sec_total,
      es.last_edition_at,
      coalesce(au.audio_bytes, 0) as audio_bytes,
      coalesce(au.audio_files, 0) as audio_files,
      coalesce(bs.builds_30d, 0) as builds_30d,
      coalesce(bs.build_errors_30d, 0) as build_errors_30d,
      coalesce(ss.signals_30d, 0) as signals_30d,
      coalesce(bm.bookmarks_count, 0) as bookmarks_count,
      coalesce(ds.glasses_count, 0) as glasses_count,
      coalesce(ds.feeds_count, 0) as feeds_count,
      coalesce(ts.tokens_count, 0) as tokens_count,
      coalesce(ip.ios_devices, 0) as ios_devices,
      coalesce(ap.android_devices, 0) as android_devices
    from digest_users du
    left join auth.users u on u.id = du.user_id
    left join g2digest.admins adm on adm.user_id = du.user_id
    left join g2digest.profiles p on p.user_id = du.user_id
    left join g2digest.briefs b on b.user_id = du.user_id
    left join edition_stats es on es.user_id = du.user_id
    left join audio_stats au on au.user_id = du.user_id
    left join build_stats bs on bs.user_id = du.user_id
    left join signal_stats ss on ss.user_id = du.user_id
    left join bookmark_stats bm on bm.user_id = du.user_id
    left join device_stats ds on ds.user_id = du.user_id
    left join token_stats ts on ts.user_id = du.user_id
    left join ios_push ip on ip.user_id = du.user_id
    left join android_push ap on ap.user_id = du.user_id
    left join best_purchase bp on bp.user_id = du.user_id
    left join ever_purchase ep on ep.user_id = du.user_id
    left join g2digest.pro_grants pg on u.email is not null and pg.email = lower(u.email)
    order by coalesce(es.editions_total, 0) desc, du.last_active_at desc
    limit v_limit
  )
  select jsonb_build_object(
    'total', (select count(*)::bigint from digest_users),
    'users', coalesce((select jsonb_agg(to_jsonb(r)) from rows r), '[]'::jsonb)
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function g2digest.admin_users(integer) from public, anon, authenticated;
grant execute on function g2digest.admin_users(integer) to service_role;

-- Returns detailed usage, editions, build runs, audio storage, and billing for one G2 Digest user.
-- Never returns token hashes, APNs/FCM tokens, or full brief/card content.
create or replace function g2digest.admin_user_detail(p_user uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = g2digest, pg_catalog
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
        'is_admin', exists(select 1 from g2digest.admins adm where adm.user_id = u.id)
      )
      from auth.users u where u.id = p_user
    ),
    'profile', (
      select jsonb_build_object('language', language, 'delivery', delivery, 'updated_at', updated_at)
      from g2digest.profiles where user_id = p_user
    ),
    'brief', (
      select jsonb_build_object(
        'brief_version', brief_version,
        'section_count', case when jsonb_typeof(config->'sections') = 'array' then jsonb_array_length(config->'sections') else 0 end,
        'updated_at', updated_at
      )
      from g2digest.briefs where user_id = p_user
    ),
    'purchases', coalesce((
      select jsonb_agg(jsonb_build_object(
        'id', id, 'source', source, 'product', product, 'tier', tier,
        'environment', environment, 'expires_at', expires_at,
        'revoked_at', revoked_at, 'signed_at', signed_at, 'updated_at', updated_at
      ) order by updated_at desc)
      from g2digest.purchases where user_id = p_user
    ), '[]'::jsonb),
    'grant', (
      select jsonb_build_object('email', email, 'until', until, 'note', note, 'granted_at', granted_at)
      from g2digest.pro_grants
      where v_email is not null and email = lower(v_email)
    ),
    'editions', coalesce((
      select jsonb_agg(to_jsonb(e))
      from (
        select date, title, status, total_cards, total_audio_sec, guide_version, brief_version, published_at
        from g2digest.editions
        where user_id = p_user
        order by date desc
        limit 25
      ) e
    ), '[]'::jsonb),
    'build_runs', coalesce((
      select jsonb_agg(to_jsonb(b))
      from (
        select action, edition_date, status, error_count, warning_count, agent_name, created_at
        from g2digest.build_runs
        where user_id = p_user
        order by created_at desc
        limit 20
      ) b
    ), '[]'::jsonb),
    'devices', coalesce((
      select jsonb_agg(jsonb_build_object('id', id, 'kind', kind, 'label', label, 'created_at', created_at, 'last_used_at', last_used_at) order by created_at desc)
      from g2digest.device_tokens where user_id = p_user and revoked_at is null
    ), '[]'::jsonb),
    'tokens', coalesce((
      select jsonb_agg(jsonb_build_object('id', id, 'name', name, 'created_at', created_at, 'last_used_at', last_used_at) order by created_at desc)
      from g2digest.access_tokens where user_id = p_user and revoked_at is null
    ), '[]'::jsonb),
    'push_devices', jsonb_build_object(
      'ios', (select count(*)::bigint from g2digest.push_devices where user_id = p_user),
      'android', (select count(*)::bigint from g2digest.fcm_devices where user_id = p_user)
    ),
    'shares_active', (
      select count(*)::bigint from g2digest.edition_shares
      where user_id = p_user and revoked_at is null and (expires_at is null or expires_at > now())
    )
  ) into v_result;

  return v_result;
end;
$$;
revoke all on function g2digest.admin_user_detail(uuid) from public, anon, authenticated;
grant execute on function g2digest.admin_user_detail(uuid) to service_role;
