-- FeedbackKit, declarative (supabase/README.md): everything lives in the `feedbackkit` schema.
-- Generate migrations with scripts/db_migration.sh feedbackkit <what>; extensions, the storage
-- bucket (`feedbackkit`) and its storage.objects policies are data statements added to the
-- migration by hand.

create schema feedbackkit;
grant usage on schema feedbackkit to anon, authenticated, service_role;

-- ---------------------------------------------------------------------- types

create type feedbackkit.membership_role as enum ('owner', 'member');

create type feedbackkit.feedback_status as enum ('new', 'in_progress', 'backlog', 'resolved', 'wont_fix');

create type feedbackkit.billing_plan as enum ('free', 'pro', 'team', 'indie');

create type feedbackkit.billing_status as enum (
  'none', 'trialing', 'active', 'past_due', 'canceled', 'unpaid', 'incomplete', 'incomplete_expired'
);

-- --------------------------------------------------------------------- tables

create table feedbackkit.organizations (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now()
);

create table feedbackkit.memberships (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references feedbackkit.organizations(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role feedbackkit.membership_role not null default 'member',
  created_at timestamptz not null default now(),
  unique (organization_id, user_id)
);
create index memberships_user_id_idx on feedbackkit.memberships(user_id);

create table feedbackkit.projects (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references feedbackkit.organizations(id) on delete cascade,
  name text not null,
  project_key text not null unique default ('pk_' || encode(extensions.gen_random_bytes(18), 'hex')),
  created_at timestamptz not null default now(),
  github_repo text,
  github_installation_id bigint,
  allowed_origins text[] not null default '{}'::text[],
  dispatch_labels text[] not null default '{}'::text[],
  dispatch_comment text,
  dispatch_copilot boolean not null default false,
  delivery_mode text not null default 'batch' check (delivery_mode in ('batch', 'branch'))
);

create table feedbackkit.organization_billing (
  organization_id uuid primary key references feedbackkit.organizations(id) on delete cascade,
  plan feedbackkit.billing_plan not null default 'free',
  status feedbackkit.billing_status not null default 'none',
  stripe_customer_id text unique,
  stripe_subscription_id text unique,
  current_period_end timestamptz,
  cancel_at_period_end boolean not null default false,
  seats integer,
  limits_exempt boolean not null default false,
  trial_ends_at timestamptz default (now() + interval '14 days'),
  active_project_id uuid references feedbackkit.projects(id) on delete set null,
  free_since timestamptz,
  updated_at timestamptz not null default now()
);

create table feedbackkit.prompt_templates (
  id uuid primary key default gen_random_uuid(),
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  template_text text not null,
  updated_at timestamptz not null default now(),
  unique (project_id)
);

create table feedbackkit.products (
  id uuid primary key default gen_random_uuid(),
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  key text not null,
  name text not null,
  description text not null default '',
  is_default boolean not null default false,
  created_at timestamptz not null default now(),
  unique (project_id, key)
);
create index products_project_id_idx on feedbackkit.products(project_id);

create table feedbackkit.feedback_items (
  id uuid primary key default gen_random_uuid(),
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  text text not null,
  screenshot_raw_path text,
  screenshot_annotated_path text,
  annotations jsonb not null default '[]'::jsonb,
  environment jsonb not null default '{}'::jsonb,
  status feedbackkit.feedback_status not null default 'new',
  edited_prompt text,
  created_at timestamptz not null default now(),
  attachment_path text,
  attachment_filename text,
  attachment_mime_type text,
  github_issue_url text,
  github_issue_number integer,
  is_archived boolean not null default false,
  products jsonb not null default '[]'::jsonb,
  product_keys text[] not null default '{}'::text[],
  logs jsonb not null default '[]'::jsonb,
  received_at timestamptz not null default now(),
  fix_stage text check (fix_stage in ('agent_working', 'pr_open', 'merged', 'shipped', 'verified', 'reopened')),
  fix_pr_url text,
  fix_pr_number integer,
  fix_commit_sha text,
  fix_summary text,
  fixed_in_build text,
  shipped_at timestamptz,
  verified_at timestamptz,
  reopen_count integer not null default 0,
  reporter_id text,
  reporter jsonb,
  notify_reporter boolean,
  resolved_at timestamptz,
  locked boolean not null default false,
  media_expired_at timestamptz
);
create index feedback_items_project_id_idx on feedbackkit.feedback_items(project_id);
create index feedback_items_project_id_is_archived_idx on feedbackkit.feedback_items(project_id, is_archived);
create index feedback_items_product_keys_idx on feedbackkit.feedback_items using gin (product_keys);
create index feedback_items_project_received_idx on feedbackkit.feedback_items(project_id, received_at desc);
create index feedback_items_project_reporter_idx on feedbackkit.feedback_items(project_id, reporter_id) where reporter_id is not null;
create index feedback_items_project_fix_stage_idx on feedbackkit.feedback_items(project_id, fix_stage);
create index feedback_items_locked_idx on feedbackkit.feedback_items(project_id) where locked;

create table feedbackkit.feedback_events (
  id uuid primary key default gen_random_uuid(),
  feedback_id uuid not null references feedbackkit.feedback_items(id) on delete cascade,
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  kind text not null check (kind in (
    'comment', 'question', 'reporter_reply', 'claimed', 'dispatched',
    'pr_opened', 'pr_merged', 'pr_closed', 'fix_committed',
    'shipped', 'verified', 'reopened', 'status_changed', 'after_screenshot', 'promoted'
  )),
  actor_type text not null check (actor_type in ('user', 'agent', 'reporter', 'system', 'github')),
  actor_user_id uuid references auth.users(id) on delete set null,
  actor_label text,
  body text,
  data jsonb not null default '{}'::jsonb,
  visible_to_reporter boolean not null default false,
  created_at timestamptz not null default now()
);
create index feedback_events_feedback_idx on feedbackkit.feedback_events(feedback_id, created_at);
create index feedback_events_project_idx on feedbackkit.feedback_events(project_id, created_at desc);

create table feedbackkit.releases (
  id uuid primary key default gen_random_uuid(),
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  build text not null,
  version text,
  commit_sha text,
  product_key text,
  channel text not null default 'beta' check (channel in ('beta', 'production', 'preview')),
  source text not null default 'cli' check (source in ('cli', 'ci')),
  promoted_at timestamptz,
  promoted_by uuid references auth.users(id) on delete set null,
  pr_number integer,
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now()
);
create index releases_project_idx on feedbackkit.releases(project_id, created_at desc);

create table feedbackkit.cli_sessions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  session_id uuid,
  label text not null default 'CLI',
  created_at timestamptz not null default now(),
  revoked_at timestamptz
);
create index cli_sessions_user_id_idx on feedbackkit.cli_sessions(user_id);

create table feedbackkit.organization_invitations (
  id uuid primary key default gen_random_uuid(),
  organization_id uuid not null references feedbackkit.organizations(id) on delete cascade,
  email text,
  role feedbackkit.membership_role not null default 'member',
  token text not null unique default ('fki_' || encode(extensions.gen_random_bytes(24), 'hex')),
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '7 days'),
  accepted_at timestamptz,
  accepted_by uuid references auth.users(id) on delete set null,
  revoked_at timestamptz
);
create index organization_invitations_org_idx on feedbackkit.organization_invitations(organization_id, created_at desc);

create table feedbackkit.notifications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  organization_id uuid not null references feedbackkit.organizations(id) on delete cascade,
  project_id uuid references feedbackkit.projects(id) on delete cascade,
  feedback_id uuid references feedbackkit.feedback_items(id) on delete cascade,
  kind text not null check (kind in (
    'new_feedback', 'reporter_reply', 'reopened', 'verified', 'fix_merged', 'member_joined', 'watched_update'
  )),
  title text not null,
  body text,
  data jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now(),
  read_at timestamptz
);
create index notifications_user_idx on feedbackkit.notifications(user_id, created_at desc);
create index notifications_user_unread_idx on feedbackkit.notifications(user_id) where read_at is null;

create table feedbackkit.notification_preferences (
  user_id uuid primary key references auth.users(id) on delete cascade,
  muted_kinds text[] not null default '{}',
  push_enabled boolean not null default true,
  updated_at timestamptz not null default now()
);

create table feedbackkit.push_devices (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  token text not null unique,
  platform text not null default 'ios' check (platform in ('ios')),
  environment text not null default 'production' check (environment in ('sandbox', 'production')),
  bundle_id text,
  created_at timestamptz not null default now(),
  last_seen_at timestamptz not null default now()
);
create index push_devices_user_idx on feedbackkit.push_devices(user_id);

create table feedbackkit.github_user_tokens (
  user_id uuid primary key references auth.users(id) on delete cascade,
  github_login text,
  access_token text not null,
  access_token_expires_at timestamptz,
  refresh_token text,
  refresh_token_expires_at timestamptz,
  updated_at timestamptz not null default now()
);

create table feedbackkit.analytics_events (
  id bigint generated always as identity primary key,
  created_at timestamptz not null default now(),
  user_id uuid references auth.users(id) on delete cascade,
  organization_id uuid references feedbackkit.organizations(id) on delete set null,
  session_id text check (char_length(session_id) <= 64),
  name text not null check (name ~ '^[a-z][a-z0-9_]{0,63}$'),
  path text check (char_length(path) <= 300),
  properties jsonb not null default '{}'::jsonb check (pg_column_size(properties) <= 2048)
);
create index analytics_events_created_idx on feedbackkit.analytics_events(created_at desc);
create index analytics_events_name_idx on feedbackkit.analytics_events(name, created_at desc);

create table feedbackkit.feedback_watchers (
  feedback_id uuid not null references feedbackkit.feedback_items(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (feedback_id, user_id)
);
create index feedback_watchers_user_idx on feedbackkit.feedback_watchers(user_id, created_at desc);

create table feedbackkit.access_tokens (
  id uuid primary key default gen_random_uuid(),
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  name text not null,
  token_hash text not null unique,
  token_prefix text not null,
  scopes text[] not null check (
    cardinality(scopes) > 0
    and scopes <@ array['releases:write', 'feedback:read', 'feedback:write', 'reporter:ask', 'previews:write', 'tokens:issue']
  ),
  expires_at timestamptz,
  parent_id uuid references feedbackkit.access_tokens(id) on delete cascade,
  feedback_id uuid references feedbackkit.feedback_items(id) on delete cascade,
  feedback_ids uuid[],
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(),
  last_used_at timestamptz,
  revoked_at timestamptz,
  check (parent_id is null or (feedback_id is not null and expires_at is not null))
);
create index access_tokens_project_idx on feedbackkit.access_tokens(project_id, created_at desc);
create index access_tokens_parent_idx on feedbackkit.access_tokens(parent_id);

-- Tester sessions: what an invited, opted-in tester did in the app (an event trace, optionally with
-- a screen video), for a coding agent to review. DESIGN.md "Tester sessions".
create table feedbackkit.testers (
  id uuid primary key default gen_random_uuid(),
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  name text not null check (char_length(name) between 1 and 80),
  code_hash text not null unique,
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(),
  last_seen_at timestamptz,
  revoked_at timestamptz
);
create index testers_project_idx on feedbackkit.testers(project_id, created_at desc);

create table feedbackkit.test_sessions (
  id uuid primary key,
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  tester_id uuid references feedbackkit.testers(id) on delete set null,
  mode text not null check (mode in ('trace', 'video')),
  started_at timestamptz not null,
  duration_ms integer not null check (duration_ms >= 0),
  environment jsonb not null default '{}'::jsonb,
  events jsonb not null default '[]'::jsonb,
  event_count integer not null default 0,
  summary jsonb not null default '{}'::jsonb,
  note text,
  video_path text,
  video_bytes bigint,
  video_state text not null default 'none' check (video_state in ('none', 'pending', 'ready', 'expired')),
  received_at timestamptz not null default now(),
  reviewed_at timestamptz
);
create index test_sessions_project_idx on feedbackkit.test_sessions(project_id, started_at desc);
create index test_sessions_received_idx on feedbackkit.test_sessions(received_at);
create index test_sessions_tester_idx on feedbackkit.test_sessions(tester_id);

create table feedbackkit.session_improvements (
  id uuid primary key default gen_random_uuid(),
  project_id uuid not null references feedbackkit.projects(id) on delete cascade,
  title text not null check (char_length(title) between 1 and 200),
  detail text not null default '' check (char_length(detail) <= 8000),
  category text not null default 'friction' check (category in ('friction', 'layout', 'speed', 'wording', 'missing', 'bug')),
  impact text not null default 'medium' check (impact in ('high', 'medium', 'low')),
  evidence jsonb not null default '[]'::jsonb,
  status text not null default 'proposed' check (status in ('proposed', 'accepted', 'rejected', 'done')),
  proposed_by text,
  decision_note text,
  result text,
  created_at timestamptz not null default now(),
  decided_at timestamptz,
  done_at timestamptz
);
create index session_improvements_project_idx on feedbackkit.session_improvements(project_id, status, created_at desc);

-- ---------------------------------------------------------------------- views

create view feedbackkit.release_readiness
with (security_invoker = true)
as
select
  r.id as release_id,
  r.project_id,
  r.build,
  r.version,
  r.commit_sha,
  r.product_key,
  r.channel,
  r.source,
  r.created_at,
  r.promoted_at,
  count(f.id) as fixes,
  count(f.id) filter (where f.fix_stage = 'verified') as verified,
  count(f.id) filter (where f.fix_stage = 'reopened') as reopened,
  count(f.id) filter (where f.fix_stage = 'shipped' and f.reporter_id is not null and f.notify_reporter is distinct from false) as awaiting,
  count(f.id) filter (where f.fix_stage = 'shipped' and (f.reporter_id is null or f.notify_reporter = false)) as unreachable,
  r.pr_number
from feedbackkit.releases r
left join feedbackkit.feedback_items f
  on f.project_id = r.project_id and f.fixed_in_build = r.build
  and (r.product_key is null or f.product_keys = '{}' or r.product_key = any(f.product_keys))
group by r.id;

create view feedbackkit.release_tokens
with (security_invoker = true)
as
select id, project_id, name, token_hash, token_prefix, created_by, created_at, last_used_at, revoked_at
from feedbackkit.access_tokens
where 'releases:write' = any(scopes) and parent_id is null;

-- ------------------------------------------------------------------ functions

create function feedbackkit.try_cast_uuid(value text)
returns uuid
language plpgsql
immutable
as $$
begin
  return value::uuid;
exception when invalid_text_representation then
  return null;
end;
$$;

create function feedbackkit.auth_organization_ids()
returns setof uuid
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return query select organization_id from feedbackkit.memberships where user_id = auth.uid();
end;
$$;

create function feedbackkit.auth_owner_organization_ids()
returns setof uuid
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return query select organization_id from feedbackkit.memberships where user_id = auth.uid() and role = 'owner';
end;
$$;

-- Lazy onboarding on the shared Supabase project (replaces the old auth.users
-- trigger, which would fire for every HEJI app's sign-ups). Idempotent and
-- safe under concurrent calls from the same user.
create function feedbackkit.ensure_default_organization()
returns uuid
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_uid uuid := auth.uid();
  v_org_id uuid;
  v_name text;
begin
  if v_uid is null then
    raise exception 'not signed in' using errcode = '42501';
  end if;

  perform pg_advisory_xact_lock(hashtext('feedbackkit_ensure_org:' || v_uid::text));

  select organization_id into v_org_id
    from feedbackkit.memberships
    where user_id = v_uid
    order by created_at
    limit 1;
  if v_org_id is not null then
    return v_org_id;
  end if;

  select coalesce(nullif(trim(raw_user_meta_data->>'organization_name'), ''), 'My Team')
    into v_name
    from auth.users
    where id = v_uid;

  insert into feedbackkit.organizations (name, created_by)
    values (coalesce(v_name, 'My Team'), v_uid)
    returning id into v_org_id;
  insert into feedbackkit.memberships (organization_id, user_id, role)
    values (v_org_id, v_uid, 'owner');
  return v_org_id;
end;
$$;

create function feedbackkit.is_org_owner(p_org_id uuid)
returns boolean
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return exists (
    select 1 from feedbackkit.memberships
    where organization_id = p_org_id and user_id = auth.uid() and role = 'owner'
  );
end;
$$;

create function feedbackkit.create_organization(p_name text)
returns uuid
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_org_id uuid;
begin
  if auth.uid() is null then
    raise exception 'not signed in' using errcode = '42501';
  end if;
  if coalesce(trim(p_name), '') = '' then
    raise exception 'name is required' using errcode = '22023';
  end if;

  insert into feedbackkit.organizations (name, created_by) values (trim(p_name), auth.uid())
    returning id into v_org_id;
  insert into feedbackkit.memberships (organization_id, user_id, role) values (v_org_id, auth.uid(), 'owner');
  return v_org_id;
end;
$$;

create function feedbackkit.delete_organization(p_org_id uuid)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  if not feedbackkit.is_org_owner(p_org_id) then
    raise exception 'only an owner can delete an organization' using errcode = '42501';
  end if;
  if (select count(*) from feedbackkit.memberships where user_id = auth.uid()) <= 1 then
    raise exception 'you can''t delete your only organization' using errcode = '22023';
  end if;
  delete from feedbackkit.organizations where id = p_org_id;
end;
$$;

create function feedbackkit.organization_members(p_org_id uuid)
returns table (
  user_id uuid,
  role feedbackkit.membership_role,
  joined_at timestamptz,
  email text,
  full_name text,
  user_name text,
  avatar_url text
)
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  if p_org_id not in (select feedbackkit.auth_organization_ids()) then
    raise exception 'organization not found or access denied' using errcode = '42501';
  end if;

  return query
    select
      m.user_id,
      m.role,
      m.created_at,
      u.email::text,
      coalesce(u.raw_user_meta_data->>'full_name', u.raw_user_meta_data->>'name'),
      coalesce(u.raw_user_meta_data->>'user_name', u.raw_user_meta_data->>'preferred_username'),
      u.raw_user_meta_data->>'avatar_url'
    from feedbackkit.memberships m
    join auth.users u on u.id = m.user_id
    where m.organization_id = p_org_id
    order by (m.role = 'owner') desc, m.created_at;
end;
$$;

create function feedbackkit.update_member_role(p_org_id uuid, p_user_id uuid, p_role feedbackkit.membership_role)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_current feedbackkit.membership_role;
begin
  if not feedbackkit.is_org_owner(p_org_id) then
    raise exception 'only an owner can change roles' using errcode = '42501';
  end if;

  select role into v_current from feedbackkit.memberships
    where organization_id = p_org_id and user_id = p_user_id
    for update;
  if v_current is null then
    raise exception 'that person isn''t a member of this organization' using errcode = '22023';
  end if;

  if v_current = 'owner' and p_role <> 'owner' and (
    select count(*) from feedbackkit.memberships where organization_id = p_org_id and role = 'owner'
  ) <= 1 then
    raise exception 'an organization needs at least one owner' using errcode = '22023';
  end if;

  update feedbackkit.memberships set role = p_role where organization_id = p_org_id and user_id = p_user_id;
end;
$$;

create function feedbackkit.remove_member(p_org_id uuid, p_user_id uuid)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_role feedbackkit.membership_role;
begin
  if p_user_id <> auth.uid() and not feedbackkit.is_org_owner(p_org_id) then
    raise exception 'only an owner can remove other members' using errcode = '42501';
  end if;

  select role into v_role from feedbackkit.memberships
    where organization_id = p_org_id and user_id = p_user_id
    for update;
  if v_role is null then
    raise exception 'that person isn''t a member of this organization' using errcode = '22023';
  end if;

  if v_role = 'owner' and (
    select count(*) from feedbackkit.memberships where organization_id = p_org_id and role = 'owner'
  ) <= 1 then
    raise exception 'an organization needs at least one owner — make someone else an owner first'
      using errcode = '22023';
  end if;

  delete from feedbackkit.memberships where organization_id = p_org_id and user_id = p_user_id;
end;
$$;

create function feedbackkit.create_invitation(
  p_org_id uuid,
  p_email text default null,
  p_role feedbackkit.membership_role default 'member'
)
returns feedbackkit.organization_invitations
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_invite feedbackkit.organization_invitations;
  v_email text := nullif(lower(trim(coalesce(p_email, ''))), '');
begin
  if not feedbackkit.is_org_owner(p_org_id) then
    raise exception 'only an owner can invite people' using errcode = '42501';
  end if;
  if v_email is not null and v_email !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' then
    raise exception 'that doesn''t look like an email address' using errcode = '22023';
  end if;

  insert into feedbackkit.organization_invitations (organization_id, email, role, created_by)
    values (p_org_id, v_email, coalesce(p_role, 'member'), auth.uid())
    returning * into v_invite;
  return v_invite;
end;
$$;

create function feedbackkit.revoke_invitation(p_invitation_id uuid)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_org_id uuid;
begin
  select organization_id into v_org_id from feedbackkit.organization_invitations where id = p_invitation_id;
  if v_org_id is null or not feedbackkit.is_org_owner(v_org_id) then
    raise exception 'invitation not found or access denied' using errcode = '42501';
  end if;
  update feedbackkit.organization_invitations set revoked_at = now()
    where id = p_invitation_id and accepted_at is null and revoked_at is null;
end;
$$;

create function feedbackkit.get_invitation(p_token text)
returns jsonb
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v_invite feedbackkit.organization_invitations;
  v_org_name text;
  v_inviter text;
begin
  select * into v_invite from feedbackkit.organization_invitations where token = p_token;
  if v_invite.id is null then
    return jsonb_build_object('status', 'not_found');
  end if;

  select name into v_org_name from feedbackkit.organizations where id = v_invite.organization_id;
  select coalesce(raw_user_meta_data->>'full_name', raw_user_meta_data->>'user_name', email)
    into v_inviter from auth.users where id = v_invite.created_by;

  return jsonb_build_object(
    'status', case
      when v_invite.revoked_at is not null then 'revoked'
      when v_invite.accepted_at is not null then 'accepted'
      when v_invite.expires_at < now() then 'expired'
      else 'pending'
    end,
    'organization_id', v_invite.organization_id,
    'organization_name', v_org_name,
    'inviter_name', v_inviter,
    'role', v_invite.role,
    'email', v_invite.email,
    'expires_at', v_invite.expires_at,
    'already_member', auth.uid() is not null and exists (
      select 1 from feedbackkit.memberships where organization_id = v_invite.organization_id and user_id = auth.uid()
    )
  );
end;
$$;

create function feedbackkit.accept_invitation(p_token text)
returns uuid
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_invite feedbackkit.organization_invitations;
  v_email text;
begin
  if auth.uid() is null then
    raise exception 'sign in to accept this invitation' using errcode = '42501';
  end if;

  select * into v_invite from feedbackkit.organization_invitations where token = p_token for update;
  if v_invite.id is null then
    raise exception 'this invitation link isn''t valid' using errcode = '22023';
  end if;

  if exists (select 1 from feedbackkit.memberships where organization_id = v_invite.organization_id and user_id = auth.uid()) then
    return v_invite.organization_id;
  end if;

  if v_invite.revoked_at is not null then
    raise exception 'this invitation was revoked' using errcode = '22023';
  end if;
  if v_invite.accepted_at is not null then
    raise exception 'this invitation was already used' using errcode = '22023';
  end if;
  if v_invite.expires_at < now() then
    raise exception 'this invitation has expired — ask for a new link' using errcode = '22023';
  end if;

  if v_invite.email is not null then
    select lower(email) into v_email from auth.users where id = auth.uid();
    if v_email is distinct from v_invite.email then
      raise exception 'this invitation is for %, but you''re signed in as %', v_invite.email, coalesce(v_email, 'an account without an email')
        using errcode = '42501';
    end if;
  end if;

  insert into feedbackkit.memberships (organization_id, user_id, role)
    values (v_invite.organization_id, auth.uid(), v_invite.role);
  update feedbackkit.organization_invitations set accepted_at = now(), accepted_by = auth.uid()
    where id = v_invite.id;
  return v_invite.organization_id;
end;
$$;

create function feedbackkit.create_default_prompt_template()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  insert into feedbackkit.prompt_templates (project_id, template_text) values (
    new.id,
    E'You are fixing an issue reported by a real user of this app. If it reads as a feature request rather than a bug, implement the requested behavior instead.\n\n'
    || E'## User''s report\n{{feedback_text}}\n\n'
    || E'## Screen\n{{screen_name}}\n\n'
    || E'## Environment\n- OS: {{os_name}} {{os_version}}\n- Device: {{device_model}}\n- App version: {{app_version}} ({{app_build}})\n- Locale: {{locale}}\n\n'
    || E'## Screenshot\nAn annotated screenshot highlighting the issue is at: {{screenshot_url}}\n\n'
    || E'## Task\nInvestigate the code for the "{{screen_name}}" screen, identify the root cause, and implement a minimal, style-consistent fix.'
  );
  return new;
end;
$$;

create function feedbackkit.create_default_billing()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  insert into feedbackkit.organization_billing (organization_id) values (new.id);
  return new;
end;
$$;

create function feedbackkit.compare_builds(a text, b text)
returns integer
language plpgsql
immutable
as $$
declare
  pa text[];
  pb text[];
  i integer;
  na numeric;
  nb numeric;
begin
  if a is null or b is null then
    return null;
  end if;
  if a = b then
    return 0;
  end if;
  if a !~ '^[0-9]+(\.[0-9]+)*$' or b !~ '^[0-9]+(\.[0-9]+)*$' then
    return null;
  end if;
  pa := string_to_array(a, '.');
  pb := string_to_array(b, '.');
  for i in 1..greatest(array_length(pa, 1), array_length(pb, 1)) loop
    na := coalesce(pa[i], '0')::numeric;
    nb := coalesce(pb[i], '0')::numeric;
    if na < nb then return -1; end if;
    if na > nb then return 1; end if;
  end loop;
  return 0;
end;
$$;

create function feedbackkit.record_release(
  p_project_id uuid,
  p_build text,
  p_version text,
  p_commit_sha text,
  p_product_key text,
  p_feedback_ids uuid[],
  p_actor_label text default 'feedbackkit release'
)
returns setof uuid
language plpgsql
security invoker
set search_path = feedbackkit
as $$
declare
  v_release_id uuid;
begin
  insert into feedbackkit.releases (project_id, build, version, commit_sha, product_key, created_by)
    values (p_project_id, p_build, p_version, p_commit_sha, p_product_key, auth.uid())
    returning id into v_release_id;

  return query
  with shipped as (
    update feedbackkit.feedback_items f
      set fix_stage = 'shipped',
          fixed_in_build = p_build,
          shipped_at = now(),
          status = case when f.status in ('resolved', 'wont_fix') then f.status else 'in_progress' end
      where f.project_id = p_project_id
        and f.id = any(p_feedback_ids)
        and f.fix_stage is distinct from 'verified'
      returning f.id
  ), events as (
    insert into feedbackkit.feedback_events (feedback_id, project_id, kind, actor_type, actor_user_id, actor_label, body, data, visible_to_reporter)
      select s.id, p_project_id, 'shipped', 'user', auth.uid(), p_actor_label,
             'Fixed in build ' || p_build || coalesce(' (' || p_version || ')', ''),
             jsonb_build_object('build', p_build, 'version', p_version, 'commit_sha', p_commit_sha, 'release_id', v_release_id),
             true
        from shipped s
      returning feedback_id
  )
  select feedback_id from events;
end;
$$;

create function feedbackkit.record_release_system(
  p_project_id uuid,
  p_build text,
  p_version text,
  p_commit_sha text,
  p_product_key text,
  p_channel text,
  p_feedback_ids uuid[],
  p_actor_label text
)
returns setof uuid
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_release_id uuid;
begin
  insert into feedbackkit.releases (project_id, build, version, commit_sha, product_key, channel, source)
    values (p_project_id, p_build, p_version, p_commit_sha, p_product_key, coalesce(p_channel, 'beta'), 'ci')
    returning id into v_release_id;

  return query
  with shipped as (
    update feedbackkit.feedback_items f
      set fix_stage = 'shipped',
          fixed_in_build = p_build,
          shipped_at = now(),
          status = case when f.status in ('resolved', 'wont_fix') then f.status else 'in_progress' end
      where f.project_id = p_project_id
        and f.id = any(p_feedback_ids)
        and f.fix_stage is distinct from 'verified'
      returning f.id
  ), events as (
    insert into feedbackkit.feedback_events (feedback_id, project_id, kind, actor_type, actor_label, body, data, visible_to_reporter)
      select s.id, p_project_id, 'shipped', 'system', p_actor_label,
             'Fixed in build ' || p_build || coalesce(' (' || p_version || ')', ''),
             jsonb_build_object('build', p_build, 'version', p_version, 'commit_sha', p_commit_sha,
                                'release_id', v_release_id, 'channel', coalesce(p_channel, 'beta')),
             true
        from shipped s
      returning feedback_id
  )
  select feedback_id from events;
end;
$$;

-- ------------------------------------------------------------ access tokens

create function feedbackkit.request_access_token()
returns feedbackkit.access_tokens
language plpgsql
stable
security definer
set search_path = feedbackkit, extensions
as $$
declare
  v_token text;
  v_row feedbackkit.access_tokens;
begin
  if auth.uid() is not null then
    return null;
  end if;
  v_token := nullif(current_setting('request.headers', true), '')::json ->> 'x-feedbackkit-token';
  if v_token is null or v_token !~ '^fk[rt]_[0-9a-f]{48}$' then
    return null;
  end if;
  select t.* into v_row
    from feedbackkit.access_tokens t
    where t.token_hash = encode(extensions.digest(v_token, 'sha256'), 'hex')
      and t.revoked_at is null
      and (t.expires_at is null or t.expires_at > now());
  if not found then
    return null;
  end if;
  if v_row.parent_id is not null and not exists (
    select 1 from feedbackkit.access_tokens p
    where p.id = v_row.parent_id and p.revoked_at is null and (p.expires_at is null or p.expires_at > now())
  ) then
    return null;
  end if;
  return v_row;
end;
$$;

create function feedbackkit.token_project(p_scope text)
returns uuid
language plpgsql
stable
security definer
set search_path = feedbackkit
as $$
declare
  v_row feedbackkit.access_tokens;
begin
  v_row := feedbackkit.request_access_token();
  if v_row.id is null or (p_scope is not null and not p_scope = any(v_row.scopes)) then
    return null;
  end if;
  return v_row.project_id;
end;
$$;

create function feedbackkit.token_feedback()
returns uuid
language plpgsql
stable
security definer
set search_path = feedbackkit
as $$
begin
  return (feedbackkit.request_access_token()).feedback_id;
end;
$$;

create function feedbackkit.token_feedback_ids()
returns uuid[]
language plpgsql
stable
security definer
set search_path = feedbackkit
as $$
declare
  v_row feedbackkit.access_tokens;
begin
  v_row := feedbackkit.request_access_token();
  if v_row.feedback_id is null then
    return null;
  end if;
  return coalesce(v_row.feedback_ids, array[v_row.feedback_id]);
end;
$$;

create function feedbackkit.new_token_plaintext(p_prefix text)
returns text
language sql
volatile
set search_path = feedbackkit, extensions
as $$
  select p_prefix || encode(extensions.gen_random_bytes(24), 'hex');
$$;

create function feedbackkit.create_access_token(
  p_project_id uuid,
  p_name text,
  p_scopes text[],
  p_expires_at timestamptz default null
)
returns text
language plpgsql
security definer
set search_path = feedbackkit, extensions
as $$
declare
  v_token text;
begin
  if not exists (
    select 1 from feedbackkit.projects
    where id = p_project_id and organization_id in (select feedbackkit.auth_organization_ids())
  ) then
    raise exception 'project not found or access denied' using errcode = '42501';
  end if;
  if coalesce(trim(p_name), '') = '' then
    raise exception 'name is required' using errcode = '22023';
  end if;
  if coalesce(cardinality(p_scopes), 0) = 0 then
    raise exception 'pick at least one scope' using errcode = '22023';
  end if;
  if p_expires_at is not null and p_expires_at <= now() then
    raise exception 'expiry must be in the future' using errcode = '22023';
  end if;

  v_token := feedbackkit.new_token_plaintext('fkt_');
  insert into feedbackkit.access_tokens (project_id, name, token_hash, token_prefix, scopes, expires_at, created_by)
    values (p_project_id, trim(p_name), encode(extensions.digest(v_token, 'sha256'), 'hex'), left(v_token, 10),
            (select array_agg(distinct s order by s) from unnest(p_scopes) s), p_expires_at, auth.uid());
  return v_token;
end;
$$;

create function feedbackkit.create_release_token(p_project_id uuid, p_name text)
returns text
language plpgsql
security definer
set search_path = feedbackkit, extensions
as $$
declare
  v_token text;
begin
  if not exists (
    select 1 from feedbackkit.projects
    where id = p_project_id and organization_id in (select feedbackkit.auth_organization_ids())
  ) then
    raise exception 'project not found or access denied' using errcode = '42501';
  end if;
  if coalesce(trim(p_name), '') = '' then
    raise exception 'name is required' using errcode = '22023';
  end if;

  v_token := feedbackkit.new_token_plaintext('fkr_');
  insert into feedbackkit.access_tokens (project_id, name, token_hash, token_prefix, scopes, created_by)
    values (p_project_id, trim(p_name), encode(extensions.digest(v_token, 'sha256'), 'hex'), left(v_token, 10),
            array['releases:write'], auth.uid());
  return v_token;
end;
$$;

create function feedbackkit.issue_access_token(
  p_feedback_id uuid,
  p_ttl_minutes integer default 60,
  p_name text default null,
  p_feedback_ids uuid[] default null
)
returns text
language plpgsql
security definer
set search_path = feedbackkit, extensions
as $$
declare
  v_parent feedbackkit.access_tokens;
  v_project uuid;
  v_ids uuid[];
  v_scopes text[];
  v_agent_scopes text[] := array['feedback:read', 'feedback:write', 'reporter:ask', 'previews:write'];
  v_token text;
begin
  select project_id into v_project from feedbackkit.feedback_items where id = p_feedback_id;
  if v_project is null then
    raise exception 'report not found or access denied' using errcode = '42501';
  end if;

  select array_agg(id order by ord) into v_ids
    from (
      select distinct on (id) id, ord
      from unnest(array[p_feedback_id] || coalesce(p_feedback_ids, '{}')) with ordinality as u(id, ord)
      where id is not null
      order by id, ord
    ) d;
  if cardinality(v_ids) > 50 then
    raise exception 'a run token covers at most 50 reports' using errcode = '22023';
  end if;
  if exists (
    select 1 from unnest(v_ids) i
    where not exists (select 1 from feedbackkit.feedback_items f where f.id = i and f.project_id = v_project)
  ) then
    raise exception 'report not found or access denied' using errcode = '42501';
  end if;

  if auth.uid() is not null then
    if v_project not in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())) then
      raise exception 'report not found or access denied' using errcode = '42501';
    end if;
    v_scopes := v_agent_scopes;
  else
    v_parent := feedbackkit.request_access_token();
    if v_parent.id is null or not 'tokens:issue' = any(v_parent.scopes) or v_parent.project_id <> v_project
       or v_parent.feedback_id is not null then
      raise exception 'report not found or access denied' using errcode = '42501';
    end if;
    select coalesce(array_agg(s order by s), '{}') into v_scopes
      from unnest(v_parent.scopes) s where s = any(v_agent_scopes);
    if cardinality(v_scopes) = 0 then
      raise exception 'this token has no agent scopes to pass on' using errcode = '42501';
    end if;
    update feedbackkit.access_tokens set last_used_at = now() where id = v_parent.id;
  end if;

  v_token := feedbackkit.new_token_plaintext('fkt_');
  insert into feedbackkit.access_tokens (project_id, name, token_hash, token_prefix, scopes, expires_at, parent_id, feedback_id, feedback_ids, created_by)
    values (v_project,
            coalesce(nullif(trim(p_name), ''), coalesce(v_parent.name || ' → ', '') || 'report ' || left(p_feedback_id::text, 8)
              || case when cardinality(v_ids) > 1 then ' +' || (cardinality(v_ids) - 1) else '' end),
            encode(extensions.digest(v_token, 'sha256'), 'hex'), left(v_token, 10), v_scopes,
            now() + make_interval(mins => greatest(5, least(coalesce(p_ttl_minutes, 60), 720))),
            v_parent.id, p_feedback_id, v_ids, auth.uid());
  return v_token;
end;
$$;

create function feedbackkit.access_token_info()
returns jsonb
language plpgsql
volatile
security definer
set search_path = feedbackkit
as $$
declare
  v_row feedbackkit.access_tokens;
begin
  v_row := feedbackkit.request_access_token();
  if v_row.id is null then
    return null;
  end if;
  update feedbackkit.access_tokens set last_used_at = now() where id = v_row.id;
  return jsonb_build_object(
    'id', v_row.id,
    'name', v_row.name,
    'project_id', v_row.project_id,
    'project_name', (select name from feedbackkit.projects where id = v_row.project_id),
    'feedback_id', v_row.feedback_id,
    'feedback_ids', case when v_row.feedback_id is null then null
                         else to_jsonb(coalesce(v_row.feedback_ids, array[v_row.feedback_id])) end,
    'scopes', to_jsonb(v_row.scopes),
    'expires_at', v_row.expires_at
  );
end;
$$;

create function feedbackkit.feedback_items_token_guard()
returns trigger
language plpgsql
as $$
declare
  v_allowed text[] := array['fix_stage', 'status', 'fix_pr_url', 'fix_pr_number', 'fix_commit_sha', 'fix_summary', 'resolved_at'];
begin
  if current_user <> 'anon' then
    return new;
  end if;
  if (to_jsonb(new) - v_allowed) is distinct from (to_jsonb(old) - v_allowed) then
    raise exception 'an access token can only change a report''s fix stage, status and fix details' using errcode = '42501';
  end if;
  if new.fix_stage is distinct from old.fix_stage
     and new.fix_stage not in ('agent_working', 'pr_open', 'merged') then
    raise exception 'an access token can''t move a report to %', new.fix_stage using errcode = '42501';
  end if;
  return new;
end;
$$;

create function feedbackkit.feedback_items_resolved_at()
returns trigger
language plpgsql
as $$
declare
  v_resolved boolean := coalesce(new.fix_stage = 'verified', false) or new.status in ('resolved', 'wont_fix');
begin
  if not v_resolved then
    new.resolved_at := null;
  elsif tg_op = 'INSERT' or old.resolved_at is null then
    new.resolved_at := now();
  else
    new.resolved_at := old.resolved_at;
  end if;
  return new;
end;
$$;

create function feedbackkit.previews_to_expire(p_limit integer default 200)
returns table (event_id uuid, path text)
language sql
stable
security definer
set search_path = feedbackkit
as $$
  select e.id, coalesce(e.data ->> 'media_path', e.data ->> 'screenshot_path')
  from feedbackkit.feedback_events e
  join feedbackkit.feedback_items f on f.id = e.feedback_id
  where e.kind = 'after_screenshot'
    and coalesce(e.data ->> 'media_path', e.data ->> 'screenshot_path') is not null
    and not (e.data ? 'expired_at')
    and (
      e.created_at < now() - interval '90 days'
      or f.resolved_at < now() - interval '14 days'
    )
  order by e.created_at
  limit p_limit;
$$;

-- -------------------------------------------------------------- plans & usage

create function feedbackkit.organization_plan(p_org_id uuid)
returns text
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v feedbackkit.organization_billing;
begin
  select * into v from feedbackkit.organization_billing where organization_id = p_org_id;
  if v.organization_id is null then
    return 'free';
  end if;
  if v.limits_exempt or v.plan::text in ('team', 'pro') then
    return 'unlimited';
  end if;
  if v.plan::text = 'indie' or (v.trial_ends_at is not null and v.trial_ends_at > now()) then
    return 'indie';
  end if;
  return 'free';
end;
$$;

create function feedbackkit.plan_limit(p_plan text, p_name text)
returns integer
language sql
immutable
as $$
  select case p_plan
    when 'free' then case p_name
      when 'projects' then 1
      when 'members' then 1
      when 'reports_per_month' then 50
      when 'retention_days' then 90
    end
    when 'indie' then case p_name
      when 'members' then 3
      when 'storage_mb' then 25600
    end
  end;
$$;

create function feedbackkit.plan_limit(p_name text)
returns integer
language sql
immutable
as $$
  select feedbackkit.plan_limit('free', p_name);
$$;

create function feedbackkit.organization_limit(p_org_id uuid, p_name text)
returns integer
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return feedbackkit.plan_limit(feedbackkit.organization_plan(p_org_id), p_name);
end;
$$;

create function feedbackkit.organization_is_limited(p_org_id uuid)
returns boolean
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return feedbackkit.organization_plan(p_org_id) = 'free';
end;
$$;

create function feedbackkit.organization_storage_bytes(p_org_id uuid)
returns bigint
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return (
    select coalesce(sum((o.metadata ->> 'size')::bigint), 0)
    from storage.objects o
    where o.bucket_id = 'feedbackkit'
      and feedbackkit.try_cast_uuid((storage.foldername(o.name))[1]) in (
        select id from feedbackkit.projects where organization_id = p_org_id
      )
  );
end;
$$;

create function feedbackkit.stamp_free_since()
returns trigger
language plpgsql
as $$
begin
  if (old.plan::text <> 'free' or old.limits_exempt)
     and new.plan::text = 'free' and not new.limits_exempt then
    new.free_since := now();
  end if;
  return new;
end;
$$;

create function feedbackkit.organization_free_since(p_org_id uuid)
returns timestamptz
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v feedbackkit.organization_billing;
begin
  select * into v from feedbackkit.organization_billing where organization_id = p_org_id;
  return greatest(v.free_since, case when v.trial_ends_at <= now() then v.trial_ends_at end);
end;
$$;

create function feedbackkit.organization_paused_project_ids(p_org_id uuid)
returns uuid[]
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v_limit integer := feedbackkit.organization_limit(p_org_id, 'projects');
  v_active uuid;
begin
  if v_limit is null then
    return '{}';
  end if;
  select active_project_id into v_active from feedbackkit.organization_billing where organization_id = p_org_id;
  return coalesce((
    select array_agg(id) from (
      select id, row_number() over (order by (id = v_active) desc nulls last, created_at, id) as rank
      from feedbackkit.projects where organization_id = p_org_id
    ) ranked
    where rank > v_limit
  ), '{}');
end;
$$;

create function feedbackkit.project_is_paused(p_project_id uuid)
returns boolean
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v_org uuid;
begin
  select organization_id into v_org from feedbackkit.projects where id = p_project_id;
  return v_org is not null and p_project_id = any (feedbackkit.organization_paused_project_ids(v_org));
end;
$$;

create function feedbackkit.set_active_project(p_org_id uuid, p_project_id uuid)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  if not feedbackkit.is_org_owner(p_org_id) then
    raise exception 'only an owner can choose the active project' using errcode = '42501';
  end if;
  if not exists (select 1 from feedbackkit.projects where id = p_project_id and organization_id = p_org_id) then
    raise exception 'that project is not in this organization' using errcode = '22023';
  end if;
  update feedbackkit.organization_billing set active_project_id = p_project_id where organization_id = p_org_id;
end;
$$;

create function feedbackkit.organization_reports_this_month(p_org_id uuid)
returns integer
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return (
    select count(*)::integer
    from feedbackkit.feedback_items f
    join feedbackkit.projects p on p.id = f.project_id
    where p.organization_id = p_org_id
      and not f.locked
      and f.received_at >= date_trunc('month', now() at time zone 'utc') at time zone 'utc'
  );
end;
$$;

create function feedbackkit.report_admission(p_project_id uuid)
returns jsonb
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v_org uuid;
  v_reports integer;
  v_storage_mb integer;
  v_paused boolean;
begin
  select organization_id into v_org from feedbackkit.projects where id = p_project_id;
  if v_org is null then
    return jsonb_build_object('locked', false, 'store_media', true, 'paused', false);
  end if;
  v_reports := feedbackkit.organization_limit(v_org, 'reports_per_month');
  v_storage_mb := feedbackkit.organization_limit(v_org, 'storage_mb');
  v_paused := feedbackkit.project_is_paused(p_project_id);
  return jsonb_build_object(
    'locked', v_paused or (v_reports is not null and feedbackkit.organization_reports_this_month(v_org) >= v_reports),
    'paused', v_paused,
    'store_media', v_storage_mb is null or feedbackkit.organization_storage_bytes(v_org) < v_storage_mb::bigint * 1024 * 1024
  );
end;
$$;

create function feedbackkit.project_accepts_report(p_project_id uuid)
returns boolean
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return true;
end;
$$;

create function feedbackkit.enforce_project_limit()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_limit integer := feedbackkit.organization_limit(new.organization_id, 'projects');
begin
  if v_limit is not null
     and (select count(*) from feedbackkit.projects where organization_id = new.organization_id) >= v_limit then
    raise exception 'The Free plan includes % project. Upgrade to Indie for unlimited projects.', v_limit
      using errcode = 'P0001', hint = 'plan_limit_projects';
  end if;
  return new;
end;
$$;

create function feedbackkit.member_limit_message(p_org_id uuid, p_limit integer)
returns text
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  if feedbackkit.organization_plan(p_org_id) = 'free' then
    return 'The Free plan is for one person. Upgrade to Indie to work with up to '
      || feedbackkit.plan_limit('indie', 'members') || ' members.';
  end if;
  return 'The Indie plan includes ' || p_limit || ' members. For a larger team, email info@hejitechllc.com.';
end;
$$;

create function feedbackkit.enforce_member_limit()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_limit integer := feedbackkit.organization_limit(new.organization_id, 'members');
begin
  if v_limit is not null
     and (select count(*) from feedbackkit.memberships where organization_id = new.organization_id) >= v_limit then
    raise exception '%', feedbackkit.member_limit_message(new.organization_id, v_limit)
      using errcode = 'P0001', hint = 'plan_limit_members';
  end if;
  return new;
end;
$$;

create function feedbackkit.enforce_invitation_limit()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_limit integer := feedbackkit.organization_limit(new.organization_id, 'members');
begin
  if v_limit is not null
     and (select count(*) from feedbackkit.memberships where organization_id = new.organization_id)
       + (select count(*) from feedbackkit.organization_invitations
          where organization_id = new.organization_id and accepted_at is null and revoked_at is null and expires_at > now())
       >= v_limit then
    raise exception '%', feedbackkit.member_limit_message(new.organization_id, v_limit)
      using errcode = 'P0001', hint = 'plan_limit_members';
  end if;
  return new;
end;
$$;

create function feedbackkit.unlock_reports_on_upgrade()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  if feedbackkit.organization_plan(new.organization_id) <> 'free' then
    update feedbackkit.feedback_items set locked = false
    where locked and project_id in (select id from feedbackkit.projects where organization_id = new.organization_id);
  end if;
  return new;
end;
$$;

create function feedbackkit.free_media_to_expire(p_limit integer default 200)
returns table (feedback_id uuid, paths text[])
language plpgsql
stable
security definer
set search_path = feedbackkit
as $$
declare
  v_window interval := make_interval(days => feedbackkit.plan_limit('free', 'retention_days'));
begin
  return query
  select f.id,
         array_remove(array[f.screenshot_raw_path, f.screenshot_annotated_path, f.attachment_path], null)
  from feedbackkit.feedback_items f
  join feedbackkit.projects p on p.id = f.project_id
  where f.media_expired_at is null
    and (f.screenshot_raw_path is not null or f.screenshot_annotated_path is not null or f.attachment_path is not null)
    and f.received_at < now() - v_window
    and feedbackkit.organization_plan(p.organization_id) = 'free'
    and coalesce(feedbackkit.organization_free_since(p.organization_id) < now() - v_window, true)
  order by f.received_at
  limit p_limit;
end;
$$;

create function feedbackkit.member_can_write(p_org_id uuid)
returns boolean
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v_limit integer := feedbackkit.organization_limit(p_org_id, 'members');
begin
  if v_limit is null then
    return true;
  end if;
  return auth.uid() in (
    select user_id from feedbackkit.memberships
    where organization_id = p_org_id
    order by (role = 'owner') desc, created_at, user_id
    limit v_limit
  );
end;
$$;

create function feedbackkit.member_can_write_project(p_project_id uuid)
returns boolean
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return feedbackkit.member_can_write((select organization_id from feedbackkit.projects where id = p_project_id));
end;
$$;

create function feedbackkit.organization_usage(p_org_id uuid)
returns jsonb
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v_plan text;
  v_free_since timestamptz;
  v_retention integer;
begin
  if p_org_id not in (select feedbackkit.auth_organization_ids()) then
    raise exception 'not a member of this organization' using errcode = '42501';
  end if;
  v_plan := feedbackkit.organization_plan(p_org_id);
  v_free_since := feedbackkit.organization_free_since(p_org_id);
  v_retention := feedbackkit.plan_limit(v_plan, 'retention_days');
  return jsonb_build_object(
    'plan', v_plan,
    'limited', v_plan = 'free',
    'trial_ends_at', (select trial_ends_at from feedbackkit.organization_billing where organization_id = p_org_id),
    'reports_this_month', feedbackkit.organization_reports_this_month(p_org_id),
    'locked_reports', (
      select count(*) from feedbackkit.feedback_items f join feedbackkit.projects p on p.id = f.project_id
      where p.organization_id = p_org_id and f.locked
    ),
    'projects', (select count(*) from feedbackkit.projects where organization_id = p_org_id),
    'members', (select count(*) from feedbackkit.memberships where organization_id = p_org_id),
    'storage_bytes', feedbackkit.organization_storage_bytes(p_org_id),
    'paused_project_ids', to_jsonb(feedbackkit.organization_paused_project_ids(p_org_id)),
    'active_project_id', (select active_project_id from feedbackkit.organization_billing where organization_id = p_org_id),
    'can_write', feedbackkit.member_can_write(p_org_id),
    'free_since', v_free_since,
    'media_grace_until', case
      when v_retention is not null and v_free_since is not null
           and v_free_since + make_interval(days => v_retention) > now()
      then v_free_since + make_interval(days => v_retention)
    end,
    'limits', jsonb_build_object(
      'projects', feedbackkit.plan_limit(v_plan, 'projects'),
      'members', feedbackkit.plan_limit(v_plan, 'members'),
      'reports_per_month', feedbackkit.plan_limit(v_plan, 'reports_per_month'),
      'storage_mb', feedbackkit.plan_limit(v_plan, 'storage_mb'),
      'retention_days', v_retention
    )
  );
end;
$$;

-- ------------------------------------------------------------- notifications

create function feedbackkit.feedback_snippet(p_text text)
returns text
language sql
immutable
as $$
  select case
    when coalesce(trim(p_text), '') = '' then '(no description)'
    when length(trim(p_text)) > 120 then left(trim(p_text), 117) || '…'
    else trim(p_text)
  end;
$$;

create function feedbackkit.notify_org_members(
  p_org_id uuid,
  p_project_id uuid,
  p_feedback_id uuid,
  p_kind text,
  p_title text,
  p_body text,
  p_exclude_user_id uuid default null,
  p_owners_only boolean default false,
  p_data jsonb default '{}'::jsonb
)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  insert into feedbackkit.notifications (user_id, organization_id, project_id, feedback_id, kind, title, body, data)
  select m.user_id, p_org_id, p_project_id, p_feedback_id, p_kind, p_title, p_body, coalesce(p_data, '{}'::jsonb)
  from feedbackkit.memberships m
  left join feedbackkit.notification_preferences np on np.user_id = m.user_id
  where m.organization_id = p_org_id
    and (p_exclude_user_id is null or m.user_id <> p_exclude_user_id)
    and (not p_owners_only or m.role = 'owner')
    and not (p_kind = any (coalesce(np.muted_kinds, '{}')));
end;
$$;

create function feedbackkit.notify_watchers(e feedbackkit.feedback_events)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_title text;
  v_project feedbackkit.projects;
  v_text text;
begin
  v_title := case e.kind
    when 'claimed' then 'An agent started working on it'
    when 'dispatched' then 'Sent to a coding agent'
    when 'pr_opened' then 'Pull request opened'
    when 'pr_closed' then 'Pull request closed'
    when 'shipped' then 'Fix shipped' || coalesce(' in build ' || (e.data->>'build'), '')
    when 'question' then 'Question sent to the reporter'
    when 'comment' then 'New note'
    when 'after_screenshot' then 'After-fix screenshot added'
    when 'status_changed' then 'Status changed'
    when 'promoted' then 'Released to production'
    else null
  end;
  if v_title is null then
    return;
  end if;

  select * into v_project from feedbackkit.projects where id = e.project_id;
  select text into v_text from feedbackkit.feedback_items where id = e.feedback_id;
  if v_project.id is null then
    return;
  end if;

  insert into feedbackkit.notifications (user_id, organization_id, project_id, feedback_id, kind, title, body, data)
  select w.user_id, v_project.organization_id, v_project.id, e.feedback_id, 'watched_update',
         v_title || ' · ' || v_project.name,
         case when e.kind in ('comment', 'question') and coalesce(trim(e.body), '') <> '' then feedbackkit.feedback_snippet(e.body)
              else feedbackkit.feedback_snippet(v_text) end,
         jsonb_build_object('event_kind', e.kind)
  from feedbackkit.feedback_watchers w
  join feedbackkit.memberships m on m.user_id = w.user_id and m.organization_id = v_project.organization_id
  left join feedbackkit.notification_preferences np on np.user_id = w.user_id
  where w.feedback_id = e.feedback_id
    and (e.actor_user_id is null or w.user_id <> e.actor_user_id)
    and not ('watched_update' = any (coalesce(np.muted_kinds, '{}')));
end;
$$;

create function feedbackkit.notify_new_feedback()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_project feedbackkit.projects;
begin
  select * into v_project from feedbackkit.projects where id = new.project_id;
  if v_project.id is null then
    return new;
  end if;
  if new.locked then
    perform feedbackkit.notify_org_members(
      v_project.organization_id, v_project.id, null, 'new_feedback',
      'Locked report in ' || v_project.name,
      case when feedbackkit.project_is_paused(v_project.id)
        then 'This project is paused on the Free plan. Upgrade to Indie to read it.'
        else 'This month''s ' || feedbackkit.plan_limit('free', 'reports_per_month') || ' Free reports are used. Upgrade to Indie to read it.'
      end
    );
    return new;
  end if;
  perform feedbackkit.notify_org_members(
    v_project.organization_id, v_project.id, new.id, 'new_feedback',
    'New feedback in ' || v_project.name,
    feedbackkit.feedback_snippet(new.text)
  );
  return new;
end;
$$;

create function feedbackkit.notify_feedback_event()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_kind text;
  v_title text;
  v_project feedbackkit.projects;
  v_text text;
  v_body text;
begin
  case new.kind
    when 'reporter_reply' then v_kind := 'reporter_reply'; v_title := 'The reporter replied';
    when 'reopened' then v_kind := 'reopened'; v_title := 'Reporter says it''s still broken';
    when 'verified' then
      v_kind := 'verified';
      v_title := case when new.actor_type = 'reporter' then 'Reporter confirmed the fix' else 'Fix marked verified' end;
    when 'pr_merged' then v_kind := 'fix_merged'; v_title := 'Fix merged';
    when 'fix_committed' then v_kind := 'fix_merged'; v_title := 'Fix committed';
    else
      perform feedbackkit.notify_watchers(new);
      return new;
  end case;

  select * into v_project from feedbackkit.projects where id = new.project_id;
  select text into v_text from feedbackkit.feedback_items where id = new.feedback_id;
  if v_project.id is null then
    return new;
  end if;

  v_body := case
    when new.kind = 'reporter_reply' and coalesce(trim(new.body), '') <> '' then feedbackkit.feedback_snippet(new.body)
    else feedbackkit.feedback_snippet(v_text)
  end;

  perform feedbackkit.notify_org_members(
    v_project.organization_id, v_project.id, new.feedback_id, v_kind,
    v_title || ' · ' || v_project.name,
    v_body,
    new.actor_user_id
  );
  return new;
end;
$$;

create function feedbackkit.notify_member_joined()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_name text;
  v_org_name text;
begin
  select coalesce(raw_user_meta_data->>'full_name', raw_user_meta_data->>'user_name', email)
    into v_name from auth.users where id = new.user_id;
  select name into v_org_name from feedbackkit.organizations where id = new.organization_id;
  perform feedbackkit.notify_org_members(
    new.organization_id, null, null, 'member_joined',
    coalesce(v_name, 'Someone') || ' joined ' || coalesce(v_org_name, 'your organization'),
    null,
    new.user_id,
    true
  );
  return new;
end;
$$;

create function feedbackkit.register_push_device(
  p_token text,
  p_environment text default 'production',
  p_bundle_id text default null
)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  if auth.uid() is null then
    raise exception 'not signed in' using errcode = '42501';
  end if;
  if coalesce(p_token, '') !~ '^[0-9a-fA-F]{32,200}$' then
    raise exception 'invalid device token' using errcode = '22023';
  end if;

  insert into feedbackkit.push_devices (user_id, token, environment, bundle_id)
    values (auth.uid(), lower(p_token), coalesce(p_environment, 'production'), p_bundle_id)
  on conflict (token) do update
    set user_id = excluded.user_id,
        environment = excluded.environment,
        bundle_id = excluded.bundle_id,
        last_seen_at = now();
end;
$$;

create function feedbackkit.unregister_push_device(p_token text)
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  delete from feedbackkit.push_devices where token = lower(p_token) and user_id = auth.uid();
end;
$$;

create function feedbackkit.dispatch_push_notification()
returns trigger
language plpgsql
security definer
set search_path = feedbackkit, extensions
as $$
declare
  v_url text;
  v_secret text;
begin
  if not exists (select 1 from feedbackkit.push_devices where user_id = new.user_id) then
    return new;
  end if;
  if exists (select 1 from feedbackkit.notification_preferences where user_id = new.user_id and not push_enabled) then
    return new;
  end if;

  select decrypted_secret into v_url from vault.decrypted_secrets where name = 'feedbackkit_functions_url';
  select decrypted_secret into v_secret from vault.decrypted_secrets where name = 'feedbackkit_push_secret';
  if v_url is null or v_secret is null then
    return new;
  end if;

  perform net.http_post(
    url := rtrim(v_url, '/') || '/send-push',
    body := jsonb_build_object('notification_id', new.id),
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', v_secret)
  );
  return new;
exception when others then
  return new;
end;
$$;

-- ---------------------------------------------------------- GitHub & account

create function feedbackkit.github_user_connection()
returns table (github_login text, connected_at timestamptz, expired boolean)
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return query
    select t.github_login,
           t.updated_at,
           coalesce(t.refresh_token_expires_at < now(), false)
    from feedbackkit.github_user_tokens t
    where t.user_id = auth.uid();
end;
$$;

create function feedbackkit.disconnect_github_user()
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
begin
  delete from feedbackkit.github_user_tokens where user_id = auth.uid();
end;
$$;

create function feedbackkit.analytics_funnel(p_since timestamptz default now() - interval '30 days')
returns jsonb
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
declare
  v_orgs uuid[];
begin
  select coalesce(array_agg(id), '{}') into v_orgs from feedbackkit.organizations where created_at >= p_since;
  return jsonb_build_object(
    'since', p_since,
    'signups', (
      select count(*) from (
        select user_id, min(created_at) as first_seen
        from feedbackkit.memberships
        group by user_id
      ) m
      where m.first_seen >= p_since
    ),
    'funnel', jsonb_build_object(
      'organizations', cardinality(v_orgs),
      'created_project', (select count(distinct organization_id) from feedbackkit.projects where organization_id = any(v_orgs)),
      'received_report', (select count(distinct p.organization_id) from feedbackkit.feedback_items f join feedbackkit.projects p on p.id = f.project_id where p.organization_id = any(v_orgs)),
      'sent_to_agent', (select count(distinct p.organization_id) from feedbackkit.feedback_events e join feedbackkit.projects p on p.id = e.project_id
                          where p.organization_id = any(v_orgs) and e.kind in ('claimed', 'dispatched')),
      'linked_fix', (select count(distinct p.organization_id) from feedbackkit.feedback_events e join feedbackkit.projects p on p.id = e.project_id
                       where p.organization_id = any(v_orgs) and e.kind in ('pr_opened', 'pr_merged', 'fix_committed')),
      'announced_build', (select count(distinct p.organization_id) from feedbackkit.releases r join feedbackkit.projects p on p.id = r.project_id where p.organization_id = any(v_orgs)),
      'reporter_verified', (select count(distinct p.organization_id) from feedbackkit.feedback_events e join feedbackkit.projects p on p.id = e.project_id
                              where p.organization_id = any(v_orgs) and e.kind = 'verified')
    ),
    'active_users_7d', (select count(distinct user_id) from feedbackkit.analytics_events where created_at >= now() - interval '7 days' and user_id is not null),
    'active_users_30d', (select count(distinct user_id) from feedbackkit.analytics_events where created_at >= now() - interval '30 days' and user_id is not null),
    'visitor_sessions_30d', (select count(distinct session_id) from feedbackkit.analytics_events where created_at >= now() - interval '30 days' and user_id is null),
    'events_30d', (select coalesce(jsonb_object_agg(name, n), '{}'::jsonb) from (
      select name, count(*) as n from feedbackkit.analytics_events
      where created_at >= now() - interval '30 days' and name <> 'page_view'
      group by name order by n desc limit 30) t),
    'top_pages_30d', (select coalesce(jsonb_object_agg(path, n), '{}'::jsonb) from (
      select path, count(*) as n from feedbackkit.analytics_events
      where created_at >= now() - interval '30 days' and name = 'page_view' and path is not null
      group by path order by n desc limit 15) t)
  );
end;
$$;

-- Deletes ONLY this user's FeedbackKit data (never auth.users, which is shared
-- by every HEJI app on this Supabase project).
create function feedbackkit.delete_my_account()
returns void
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_uid uuid := auth.uid();
  r record;
begin
  if v_uid is null then
    raise exception 'not signed in' using errcode = '42501';
  end if;

  for r in
    select o.id, o.name,
           exists (select 1 from feedbackkit.memberships x where x.organization_id = o.id and x.user_id <> v_uid) as has_others,
           exists (select 1 from feedbackkit.memberships x where x.organization_id = o.id and x.user_id <> v_uid and x.role = 'owner') as has_other_owner
    from feedbackkit.memberships m
    join feedbackkit.organizations o on o.id = m.organization_id
    where m.user_id = v_uid
  loop
    if r.has_others and not r.has_other_owner
       and exists (select 1 from feedbackkit.memberships where organization_id = r.id and user_id = v_uid and role = 'owner') then
      raise exception 'Make someone else an owner of "%" first, or remove its other members.', r.name
        using errcode = '22023';
    end if;
    if not r.has_others and exists (
      select 1 from feedbackkit.organization_billing b
      where b.organization_id = r.id and b.plan <> 'free' and b.status in ('active', 'trialing', 'past_due')
    ) then
      raise exception 'Cancel the paid plan for "%" on the Billing page first.', r.name
        using errcode = '22023';
    end if;
  end loop;

  delete from feedbackkit.organizations o
  where o.id in (select organization_id from feedbackkit.memberships where user_id = v_uid)
    and not exists (select 1 from feedbackkit.memberships x where x.organization_id = o.id and x.user_id <> v_uid);

  delete from feedbackkit.memberships where user_id = v_uid;
  delete from feedbackkit.cli_sessions where user_id = v_uid;
  delete from feedbackkit.notifications where user_id = v_uid;
  delete from feedbackkit.notification_preferences where user_id = v_uid;
  delete from feedbackkit.push_devices where user_id = v_uid;
  delete from feedbackkit.github_user_tokens where user_id = v_uid;
  delete from feedbackkit.analytics_events where user_id = v_uid;
  delete from feedbackkit.feedback_watchers where user_id = v_uid;

  update feedbackkit.organizations set created_by = null where created_by = v_uid;
  update feedbackkit.feedback_events set actor_user_id = null where actor_user_id = v_uid;
  update feedbackkit.releases set created_by = null where created_by = v_uid;
  update feedbackkit.releases set promoted_by = null where promoted_by = v_uid;
  update feedbackkit.organization_invitations set created_by = null where created_by = v_uid;
  update feedbackkit.organization_invitations set accepted_by = null where accepted_by = v_uid;
  update feedbackkit.access_tokens set created_by = null where created_by = v_uid;
end;
$$;

create function feedbackkit.my_sole_organization_storage_paths()
returns setof text
language plpgsql
security definer
stable
set search_path = feedbackkit
as $$
begin
  return query
    with sole as (
      select m.organization_id from feedbackkit.memberships m
      where m.user_id = auth.uid()
        and not exists (select 1 from feedbackkit.memberships x where x.organization_id = m.organization_id and x.user_id <> auth.uid())
    ), items as (
      select f.* from feedbackkit.feedback_items f join feedbackkit.projects p on p.id = f.project_id
      where p.organization_id in (select organization_id from sole)
    )
    select x from items, unnest(array[items.screenshot_raw_path, items.screenshot_annotated_path, items.attachment_path]) as x where x is not null
    union
    select e.data->>'screenshot_path' from feedbackkit.feedback_events e join feedbackkit.projects p on p.id = e.project_id
    where p.organization_id in (select organization_id from sole) and e.data ? 'screenshot_path'
    union
    select e.data->>'screenshot_annotated_path' from feedbackkit.feedback_events e join feedbackkit.projects p on p.id = e.project_id
    where p.organization_id in (select organization_id from sole) and e.data ? 'screenshot_annotated_path'
    union
    select e.data->>'screenshot_raw_path' from feedbackkit.feedback_events e join feedbackkit.projects p on p.id = e.project_id
    where p.organization_id in (select organization_id from sole) and e.data ? 'screenshot_raw_path';
end;
$$;

-- ------------------------------------------------------------------ triggers

create trigger on_project_created
  after insert on feedbackkit.projects
  for each row execute function feedbackkit.create_default_prompt_template();

create trigger on_organization_created
  after insert on feedbackkit.organizations
  for each row execute function feedbackkit.create_default_billing();

create trigger on_feedback_created_notify
  after insert on feedbackkit.feedback_items
  for each row execute function feedbackkit.notify_new_feedback();

create trigger on_feedback_event_notify
  after insert on feedbackkit.feedback_events
  for each row execute function feedbackkit.notify_feedback_event();

create trigger on_membership_created_notify
  after insert on feedbackkit.memberships
  for each row execute function feedbackkit.notify_member_joined();

create trigger on_notification_created_push
  after insert on feedbackkit.notifications
  for each row execute function feedbackkit.dispatch_push_notification();

create trigger enforce_project_limit
  before insert on feedbackkit.projects
  for each row execute function feedbackkit.enforce_project_limit();

create trigger enforce_member_limit
  before insert on feedbackkit.memberships
  for each row execute function feedbackkit.enforce_member_limit();

create trigger enforce_invitation_limit
  before insert on feedbackkit.organization_invitations
  for each row execute function feedbackkit.enforce_invitation_limit();

create trigger feedback_items_token_guard
  before update on feedbackkit.feedback_items
  for each row execute function feedbackkit.feedback_items_token_guard();

create trigger feedback_items_resolved_at
  before insert or update of fix_stage, status on feedbackkit.feedback_items
  for each row execute function feedbackkit.feedback_items_resolved_at();

create trigger unlock_reports_on_upgrade
  after update of plan, limits_exempt, trial_ends_at on feedbackkit.organization_billing
  for each row execute function feedbackkit.unlock_reports_on_upgrade();

create trigger stamp_free_since
  before update of plan, limits_exempt on feedbackkit.organization_billing
  for each row execute function feedbackkit.stamp_free_since();

-- ----------------------------------------------------------------------- RLS

-- A tester's invite code is shown once and stored hashed, like an access token. 12 characters of a
-- 32-letter alphabet without look-alikes (60 bits), so it can be typed from another screen.
create function feedbackkit.create_tester(p_project_id uuid, p_name text)
returns text
language plpgsql
security definer
set search_path = feedbackkit
as $$
declare
  v_alphabet constant text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
  v_bytes bytea := extensions.gen_random_bytes(12);
  v_code text := '';
begin
  -- member_can_write_project only asks about read-only seats: it's true for anyone on an unlimited
  -- plan, so membership is checked here too.
  if not exists (
    select 1 from feedbackkit.projects
    where id = p_project_id and organization_id in (select feedbackkit.auth_organization_ids())
  ) or not feedbackkit.member_can_write_project(p_project_id) then
    raise exception 'You can''t add testers to this project.' using errcode = '42501';
  end if;
  for i in 0..11 loop
    v_code := v_code || substr(v_alphabet, (get_byte(v_bytes, i) % 32) + 1, 1);
  end loop;
  insert into feedbackkit.testers (project_id, name, code_hash, created_by)
  values (p_project_id, trim(p_name), encode(extensions.digest(v_code, 'sha256'), 'hex'), auth.uid());
  return substr(v_code, 1, 4) || '-' || substr(v_code, 5, 4) || '-' || substr(v_code, 9, 4);
end;
$$;

alter table feedbackkit.organizations enable row level security;
alter table feedbackkit.memberships enable row level security;
alter table feedbackkit.projects enable row level security;
alter table feedbackkit.organization_billing enable row level security;
alter table feedbackkit.prompt_templates enable row level security;
alter table feedbackkit.products enable row level security;
alter table feedbackkit.feedback_items enable row level security;
alter table feedbackkit.feedback_events enable row level security;
alter table feedbackkit.releases enable row level security;
alter table feedbackkit.cli_sessions enable row level security;
alter table feedbackkit.organization_invitations enable row level security;
alter table feedbackkit.notifications enable row level security;
alter table feedbackkit.notification_preferences enable row level security;
alter table feedbackkit.push_devices enable row level security;
alter table feedbackkit.github_user_tokens enable row level security;
alter table feedbackkit.analytics_events enable row level security;
alter table feedbackkit.feedback_watchers enable row level security;
alter table feedbackkit.access_tokens enable row level security;
alter table feedbackkit.testers enable row level security;
alter table feedbackkit.test_sessions enable row level security;
alter table feedbackkit.session_improvements enable row level security;

create policy "members can read their orgs"
  on feedbackkit.organizations for select
  using (id in (select feedbackkit.auth_organization_ids()));

create policy "owners can rename their orgs"
  on feedbackkit.organizations for update
  using (id in (select feedbackkit.auth_owner_organization_ids()))
  with check (id in (select feedbackkit.auth_owner_organization_ids()));

create policy "members can read memberships in their orgs"
  on feedbackkit.memberships for select
  using (organization_id in (select feedbackkit.auth_organization_ids()));

create policy "members can manage projects in their orgs"
  on feedbackkit.projects for all
  using (organization_id in (select feedbackkit.auth_organization_ids()))
  with check (organization_id in (select feedbackkit.auth_organization_ids()));

create policy "tokens can read their project"
  on feedbackkit.projects for select to anon
  using (id = (select feedbackkit.token_project(null)));

create policy "members can read their org's billing"
  on feedbackkit.organization_billing for select
  using (organization_id in (select feedbackkit.auth_organization_ids()));

create policy "members can manage prompt templates in their orgs"
  on feedbackkit.prompt_templates for all
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

create policy "tokens can read prompt templates"
  on feedbackkit.prompt_templates for select to anon
  using (project_id = (select feedbackkit.token_project('feedback:read')));

create policy "members can manage products in their orgs"
  on feedbackkit.products for all
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

create policy "tokens can read products"
  on feedbackkit.products for select to anon
  using (project_id = (select feedbackkit.token_project('feedback:read')));

create policy "members can manage feedback in their orgs"
  on feedbackkit.feedback_items for all
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

create policy "tokens can read reports"
  on feedbackkit.feedback_items for select to anon
  using (
    project_id = (select feedbackkit.token_project('feedback:read'))
    and ((select feedbackkit.token_feedback_ids()) is null or id = any((select feedbackkit.token_feedback_ids())::uuid[]))
  );

create policy "tokens can update reports"
  on feedbackkit.feedback_items for update to anon
  using (
    project_id = (select feedbackkit.token_project('feedback:write'))
    and ((select feedbackkit.token_feedback_ids()) is null or id = any((select feedbackkit.token_feedback_ids())::uuid[]))
  )
  with check (
    project_id = (select feedbackkit.token_project('feedback:write'))
    and ((select feedbackkit.token_feedback_ids()) is null or id = any((select feedbackkit.token_feedback_ids())::uuid[]))
  );

create policy "locked reports are hidden"
  on feedbackkit.feedback_items as restrictive for select
  using (not locked);

create policy "members can read events in their orgs"
  on feedbackkit.feedback_events for select
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

create policy "members can add events in their orgs"
  on feedbackkit.feedback_events for insert
  with check (
    project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids()))
    and actor_type in ('user', 'agent')
    and actor_user_id = auth.uid()
    and exists (
      select 1 from feedbackkit.feedback_items f where f.id = feedback_id and f.project_id = feedback_events.project_id
    )
  );

create policy "tokens can read timelines"
  on feedbackkit.feedback_events for select to anon
  using (
    project_id = (select feedbackkit.token_project('feedback:read'))
    and ((select feedbackkit.token_feedback_ids()) is null or feedback_id = any((select feedbackkit.token_feedback_ids())::uuid[]))
  );

create policy "tokens can add agent events"
  on feedbackkit.feedback_events for insert to anon
  with check (
    project_id = (select feedbackkit.token_project('feedback:write'))
    and ((select feedbackkit.token_feedback_ids()) is null or feedback_id = any((select feedbackkit.token_feedback_ids())::uuid[]))
    and actor_type = 'agent'
    and actor_user_id is null
    and kind in ('comment', 'question', 'claimed', 'pr_opened', 'pr_merged', 'status_changed')
    and (
      (kind <> 'question' and visible_to_reporter = false)
      or project_id = (select feedbackkit.token_project('reporter:ask'))
    )
    and exists (
      select 1 from feedbackkit.feedback_items f where f.id = feedback_id and f.project_id = feedback_events.project_id
    )
  );

create policy "members can manage releases in their orgs"
  on feedbackkit.releases for all
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

create policy "tokens can read releases"
  on feedbackkit.releases for select to anon
  using (project_id = (select feedbackkit.token_project('feedback:read')));

create policy "users can view their own cli sessions"
  on feedbackkit.cli_sessions for select
  using (user_id = auth.uid());

create policy "users can create their own cli sessions"
  on feedbackkit.cli_sessions for insert
  with check (user_id = auth.uid());

create policy "users can revoke their own cli sessions"
  on feedbackkit.cli_sessions for update
  using (user_id = auth.uid())
  with check (user_id = auth.uid());

create policy "owners can read invitations"
  on feedbackkit.organization_invitations for select
  using (organization_id in (select feedbackkit.auth_owner_organization_ids()));

create policy "users can read their notifications"
  on feedbackkit.notifications for select
  using (user_id = auth.uid());

create policy "users can mark their notifications read"
  on feedbackkit.notifications for update
  using (user_id = auth.uid())
  with check (user_id = auth.uid());

create policy "users can delete their notifications"
  on feedbackkit.notifications for delete
  using (user_id = auth.uid());

create policy "users can manage their notification preferences"
  on feedbackkit.notification_preferences for all
  using (user_id = auth.uid())
  with check (user_id = auth.uid());

create policy "users can see their push devices"
  on feedbackkit.push_devices for select
  using (user_id = auth.uid());

create policy "users can remove their push devices"
  on feedbackkit.push_devices for delete
  using (user_id = auth.uid());

create policy "members record their own events"
  on feedbackkit.analytics_events for insert to authenticated
  with check (
    user_id = auth.uid()
    and (organization_id is null or organization_id in (select feedbackkit.auth_organization_ids()))
  );

create policy "visitors record page views"
  on feedbackkit.analytics_events for insert to anon
  with check (user_id is null and organization_id is null and name = 'page_view');

create policy "members manage their own watches"
  on feedbackkit.feedback_watchers for all
  using (user_id = auth.uid() and exists (select 1 from feedbackkit.feedback_items f where f.id = feedback_id))
  with check (user_id = auth.uid() and exists (select 1 from feedbackkit.feedback_items f where f.id = feedback_id));

create policy "members can read access tokens in their orgs"
  on feedbackkit.access_tokens for select to authenticated
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

create policy "members can revoke access tokens in their orgs"
  on feedbackkit.access_tokens for update to authenticated
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

-- Restrictive read-only-member policies (0029_downgrade_pause).
create policy "members can read testers in their orgs"
  on feedbackkit.testers for select to authenticated
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));
create policy "members can revoke testers in their orgs"
  on feedbackkit.testers for update to authenticated
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));
create policy "members can read sessions in their orgs"
  on feedbackkit.test_sessions for select to authenticated
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));
create policy "members can mark sessions reviewed in their orgs"
  on feedbackkit.test_sessions for update to authenticated
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));
create policy "members can manage improvements in their orgs"
  on feedbackkit.session_improvements for all to authenticated
  using (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())))
  with check (project_id in (select id from feedbackkit.projects where organization_id in (select feedbackkit.auth_organization_ids())));

create policy "read-only members can't update" on feedbackkit.testers as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.test_sessions as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't insert" on feedbackkit.session_improvements as restrictive for insert to authenticated with check (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.session_improvements as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't delete" on feedbackkit.session_improvements as restrictive for delete to authenticated using (feedbackkit.member_can_write_project(project_id));

create policy "read-only members can't insert" on feedbackkit.projects as restrictive for insert to authenticated with check (feedbackkit.member_can_write(organization_id));
create policy "read-only members can't update" on feedbackkit.projects as restrictive for update to authenticated using (feedbackkit.member_can_write(organization_id));
create policy "read-only members can't delete" on feedbackkit.projects as restrictive for delete to authenticated using (feedbackkit.member_can_write(organization_id));

create policy "read-only members can't insert" on feedbackkit.feedback_items as restrictive for insert to authenticated with check (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.feedback_items as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't delete" on feedbackkit.feedback_items as restrictive for delete to authenticated using (feedbackkit.member_can_write_project(project_id));

create policy "read-only members can't insert" on feedbackkit.feedback_events as restrictive for insert to authenticated with check (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.feedback_events as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't delete" on feedbackkit.feedback_events as restrictive for delete to authenticated using (feedbackkit.member_can_write_project(project_id));

create policy "read-only members can't insert" on feedbackkit.products as restrictive for insert to authenticated with check (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.products as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't delete" on feedbackkit.products as restrictive for delete to authenticated using (feedbackkit.member_can_write_project(project_id));

create policy "read-only members can't insert" on feedbackkit.prompt_templates as restrictive for insert to authenticated with check (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.prompt_templates as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't delete" on feedbackkit.prompt_templates as restrictive for delete to authenticated using (feedbackkit.member_can_write_project(project_id));

create policy "read-only members can't insert" on feedbackkit.releases as restrictive for insert to authenticated with check (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.releases as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't delete" on feedbackkit.releases as restrictive for delete to authenticated using (feedbackkit.member_can_write_project(project_id));

create policy "read-only members can't insert" on feedbackkit.access_tokens as restrictive for insert to authenticated with check (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't update" on feedbackkit.access_tokens as restrictive for update to authenticated using (feedbackkit.member_can_write_project(project_id));
create policy "read-only members can't delete" on feedbackkit.access_tokens as restrictive for delete to authenticated using (feedbackkit.member_can_write_project(project_id));

-- ------------------------------------------------------------------ realtime

alter publication supabase_realtime add table feedbackkit.notifications;

-- -------------------------------------------------------------------- grants

grant select, insert, update, delete on feedbackkit.organizations to authenticated, service_role;
grant select, insert, update, delete on feedbackkit.memberships to authenticated, service_role;
grant select, insert, update, delete on feedbackkit.projects to authenticated, service_role;
grant select on feedbackkit.projects to anon;
grant select, insert, update, delete on feedbackkit.organization_billing to authenticated, service_role;
grant select, insert, update, delete on feedbackkit.prompt_templates to authenticated, service_role;
grant select on feedbackkit.prompt_templates to anon;
grant select, insert, update, delete on feedbackkit.products to authenticated, service_role;
grant select on feedbackkit.products to anon;
grant select, insert, update, delete on feedbackkit.feedback_items to authenticated, service_role;
grant select, update on feedbackkit.feedback_items to anon;
grant select, insert, update, delete on feedbackkit.feedback_events to authenticated, service_role;
grant select, insert on feedbackkit.feedback_events to anon;
grant select, insert, update, delete on feedbackkit.releases to authenticated, service_role;
grant select on feedbackkit.releases to anon;
grant select, insert, update, delete on feedbackkit.cli_sessions to authenticated, service_role;
grant select, insert, update, delete on feedbackkit.organization_invitations to authenticated, service_role;
grant select, delete on feedbackkit.notifications to authenticated;
grant update (read_at) on feedbackkit.notifications to authenticated;
grant select, insert, update, delete on feedbackkit.notifications to service_role;
grant select, insert, update, delete on feedbackkit.notification_preferences to authenticated, service_role;
grant select, insert, update, delete on feedbackkit.push_devices to authenticated, service_role;
grant select, insert, update, delete on feedbackkit.github_user_tokens to service_role;
grant select, insert, update, delete on feedbackkit.analytics_events to authenticated, service_role;
grant insert on feedbackkit.analytics_events to anon;
grant select, insert, update, delete on feedbackkit.feedback_watchers to authenticated, service_role;
grant select, insert, update, delete on feedbackkit.access_tokens to authenticated, service_role;
-- Members see testers but not their code hashes, and change only what they own: revoking, reviewing.
grant select (id, project_id, name, created_by, created_at, last_seen_at, revoked_at) on feedbackkit.testers to authenticated;
grant update (name, revoked_at) on feedbackkit.testers to authenticated;
grant select, insert, update, delete on feedbackkit.testers to service_role;
grant select on feedbackkit.test_sessions to authenticated;
grant update (reviewed_at) on feedbackkit.test_sessions to authenticated;
grant select, insert, update, delete on feedbackkit.test_sessions to service_role;
grant select, insert, update, delete on feedbackkit.session_improvements to authenticated, service_role;

grant select on feedbackkit.release_readiness to anon, authenticated, service_role;
grant select on feedbackkit.release_tokens to authenticated, service_role;

grant usage, select on sequence feedbackkit.analytics_events_id_seq to anon, authenticated, service_role;

-- Function execution grants (remember: revoking from public also takes it from service_role).
revoke all on function feedbackkit.ensure_default_organization() from public;
grant execute on function feedbackkit.ensure_default_organization() to authenticated, service_role;

revoke all on function feedbackkit.is_org_owner(uuid) from public;
grant execute on function feedbackkit.is_org_owner(uuid) to authenticated, service_role;

revoke all on function feedbackkit.create_organization(text) from public;
grant execute on function feedbackkit.create_organization(text) to authenticated, service_role;

revoke all on function feedbackkit.delete_organization(uuid) from public;
grant execute on function feedbackkit.delete_organization(uuid) to authenticated, service_role;

revoke all on function feedbackkit.organization_members(uuid) from public;
grant execute on function feedbackkit.organization_members(uuid) to authenticated, service_role;

revoke all on function feedbackkit.update_member_role(uuid, uuid, feedbackkit.membership_role) from public;
grant execute on function feedbackkit.update_member_role(uuid, uuid, feedbackkit.membership_role) to authenticated, service_role;

revoke all on function feedbackkit.remove_member(uuid, uuid) from public;
grant execute on function feedbackkit.remove_member(uuid, uuid) to authenticated, service_role;

revoke all on function feedbackkit.create_invitation(uuid, text, feedbackkit.membership_role) from public;
grant execute on function feedbackkit.create_invitation(uuid, text, feedbackkit.membership_role) to authenticated, service_role;

revoke all on function feedbackkit.revoke_invitation(uuid) from public;
grant execute on function feedbackkit.revoke_invitation(uuid) to authenticated, service_role;

revoke all on function feedbackkit.get_invitation(text) from public;
grant execute on function feedbackkit.get_invitation(text) to anon, authenticated, service_role;

revoke all on function feedbackkit.accept_invitation(text) from public;
grant execute on function feedbackkit.accept_invitation(text) to authenticated, service_role;

revoke all on function feedbackkit.record_release_system(uuid, text, text, text, text, text, uuid[], text) from public;
grant execute on function feedbackkit.record_release_system(uuid, text, text, text, text, text, uuid[], text) to service_role;

revoke all on function feedbackkit.request_access_token() from public;
grant execute on function feedbackkit.request_access_token() to service_role;

revoke all on function feedbackkit.token_project(text) from public;
grant execute on function feedbackkit.token_project(text) to anon, authenticated, service_role;

revoke all on function feedbackkit.token_feedback() from public;
grant execute on function feedbackkit.token_feedback() to anon, authenticated, service_role;

revoke all on function feedbackkit.token_feedback_ids() from public;
grant execute on function feedbackkit.token_feedback_ids() to anon, authenticated, service_role;

revoke all on function feedbackkit.new_token_plaintext(text) from public;
grant execute on function feedbackkit.new_token_plaintext(text) to service_role;

revoke all on function feedbackkit.create_access_token(uuid, text, text[], timestamptz) from public;
grant execute on function feedbackkit.create_access_token(uuid, text, text[], timestamptz) to authenticated, service_role;

revoke all on function feedbackkit.create_release_token(uuid, text) from public;
grant execute on function feedbackkit.create_release_token(uuid, text) to authenticated, service_role;

revoke all on function feedbackkit.issue_access_token(uuid, integer, text, uuid[]) from public;
grant execute on function feedbackkit.issue_access_token(uuid, integer, text, uuid[]) to anon, authenticated, service_role;

revoke all on function feedbackkit.access_token_info() from public;
grant execute on function feedbackkit.access_token_info() to anon, service_role;

revoke all on function feedbackkit.previews_to_expire(integer) from public;
grant execute on function feedbackkit.previews_to_expire(integer) to service_role;

revoke all on function feedbackkit.notify_org_members(uuid, uuid, uuid, text, text, text, uuid, boolean, jsonb) from public;
grant execute on function feedbackkit.notify_org_members(uuid, uuid, uuid, text, text, text, uuid, boolean, jsonb) to service_role;

revoke all on function feedbackkit.notify_watchers(feedbackkit.feedback_events) from public;
grant execute on function feedbackkit.notify_watchers(feedbackkit.feedback_events) to service_role;

revoke all on function feedbackkit.register_push_device(text, text, text) from public;
grant execute on function feedbackkit.register_push_device(text, text, text) to authenticated, service_role;

revoke all on function feedbackkit.unregister_push_device(text) from public;
grant execute on function feedbackkit.unregister_push_device(text) to authenticated, service_role;

revoke all on function feedbackkit.github_user_connection() from public;
grant execute on function feedbackkit.github_user_connection() to authenticated, service_role;

revoke all on function feedbackkit.disconnect_github_user() from public;
grant execute on function feedbackkit.disconnect_github_user() to authenticated, service_role;

revoke all on function feedbackkit.set_active_project(uuid, uuid) from public;
grant execute on function feedbackkit.set_active_project(uuid, uuid) to authenticated, service_role;

revoke all on function feedbackkit.report_admission(uuid) from public;
grant execute on function feedbackkit.report_admission(uuid) to service_role;

revoke all on function feedbackkit.project_accepts_report(uuid) from public;
grant execute on function feedbackkit.project_accepts_report(uuid) to service_role;

revoke all on function feedbackkit.free_media_to_expire(integer) from public;
grant execute on function feedbackkit.free_media_to_expire(integer) to service_role;

revoke all on function feedbackkit.member_can_write(uuid) from public;
grant execute on function feedbackkit.member_can_write(uuid) to authenticated, service_role;

revoke all on function feedbackkit.organization_usage(uuid) from public;
grant execute on function feedbackkit.organization_usage(uuid) to authenticated, service_role;

revoke all on function feedbackkit.analytics_funnel(timestamptz) from public;
grant execute on function feedbackkit.analytics_funnel(timestamptz) to service_role;

revoke all on function feedbackkit.delete_my_account() from public;
grant execute on function feedbackkit.delete_my_account() to authenticated, service_role;

revoke all on function feedbackkit.my_sole_organization_storage_paths() from public;
grant execute on function feedbackkit.my_sole_organization_storage_paths() to authenticated, service_role;

revoke all on function feedbackkit.create_tester(uuid, text) from public;
grant execute on function feedbackkit.create_tester(uuid, text) to authenticated, service_role;
