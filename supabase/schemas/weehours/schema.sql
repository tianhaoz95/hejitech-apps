-- Wee Hours, declarative (supabase/README.md): everything lives in the `weehours` schema.
-- Generate migrations with scripts/db_migration.sh weehours <what>; the storage bucket and its
-- policies are data statements added to the migration by hand (see the init migration).
--
-- Household event log. Append-only: clients insert events and never update or delete them;
-- edits, undos and duplicate resolutions are events themselves (see projects/weehours/spec/event-types.json).

create schema weehours;
-- A non-public schema gets no Data API privileges by default; RLS below decides what rows clients see.
grant usage on schema weehours to anon, authenticated, service_role;

create table weehours.households (
  id uuid primary key,
  name text not null,
  settings jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);

-- A household's children. `settings` holds per-child overrides (color, bottle_ml, default_feed);
-- archived children keep their log but leave the apps' child pickers.
create table weehours.babies (
  id uuid primary key,
  household_id uuid not null references weehours.households(id) on delete cascade,
  name text not null,
  birth_date date,
  settings jsonb not null default '{}'::jsonb,
  position integer not null default 0,
  archived_at timestamptz,
  created_at timestamptz not null default now()
);

create table weehours.members (
  household_id uuid not null references weehours.households(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  display_name text not null,
  -- owner (one per household: created it, or was handed it), parent (everything but the owner's
  -- own powers) or caregiver (logs; `perms` switches the rest on, see weehours.can)
  role text not null default 'parent' check (role in ('owner', 'parent', 'caregiver')),
  perms jsonb not null default '{}'::jsonb,
  avatar text,                       -- a premade avatar's key (the apps' Avatars), null = initial
  joined_at timestamptz not null default now(),
  primary key (household_id, user_id)
);
create unique index members_one_household on weehours.members(user_id);
create unique index members_one_owner on weehours.members(household_id) where role = 'owner';

create table weehours.invites (
  code text primary key,
  household_id uuid not null references weehours.households(id) on delete cascade,
  created_by uuid not null references auth.users(id) on delete cascade,
  expires_at timestamptz not null default now() + interval '7 days',
  role text not null default 'parent' check (role in ('parent', 'caregiver')),   -- what the invitee joins as
  perms jsonb not null default '{}'::jsonb
);

create table weehours.events (
  id uuid primary key,
  household_id uuid not null references weehours.households(id) on delete cascade,
  baby_id uuid not null,
  type text not null,
  fields jsonb not null default '{}'::jsonb,
  occurred_at timestamptz not null,
  logged_at timestamptz not null,
  logged_by uuid not null,
  provenance jsonb not null,
  supersedes uuid,
  session_id uuid,
  seq bigint generated always as identity unique,
  received_at timestamptz not null default now(),
  constraint provenance_complete check (provenance ? 'surface' and provenance ? 'input')
);
create index events_household_seq on weehours.events(household_id, seq);
create index events_household_occurred on weehours.events(household_id, occurred_at);

-- Voice entries waiting for a phone (glasses upload audio here; any household phone processes).
create table weehours.captures (
  id uuid primary key,
  household_id uuid not null references weehours.households(id) on delete cascade,
  surface text not null,
  captured_at timestamptz not null,
  logged_by uuid not null,
  audio_path text,
  transcript text,
  attach_to uuid,
  baby_id uuid,                  -- the child the device was set to; a name in the transcript wins
  status text not null default 'pending' check (status in ('pending', 'needs_review', 'done', 'dismissed', 'failed')),
  interpretation jsonb,
  processed_by uuid,
  processed_at timestamptz,
  created_at timestamptz not null default now()
);
create index captures_open on weehours.captures(household_id, status);

create table weehours.entitlements (
  household_id uuid primary key references weehours.households(id) on delete cascade,
  trial_started_at timestamptz not null default now(),
  plan text check (plan in ('monthly', 'yearly', 'lifetime')),
  expires_at timestamptz,
  source text not null default 'storekit-sandbox',
  updated_at timestamptz not null default now()
);

-- Personal access tokens for MCP agents that cannot do OAuth. Only a hash is stored.
create table weehours.access_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  household_id uuid not null references weehours.households(id) on delete cascade,
  name text not null,
  scope text not null check (scope in ('read', 'write')),
  token_hash text not null unique,
  created_at timestamptz not null default now(),
  last_used_at timestamptz,
  revoked_at timestamptz
);

-- ---------------------------------------------------------------- access rules

create or replace function weehours.my_household_id() returns uuid
language sql stable security definer set search_path = weehours, extensions as $$
  select household_id from weehours.members where user_id = auth.uid() limit 1
$$;

-- Your role in your household (null without one).
create or replace function weehours.my_role() returns text
language sql stable security definer set search_path = weehours, extensions as $$
  select role from weehours.members where user_id = auth.uid() limit 1
$$;

-- What you may do beyond logging: owners and parents everything; a caregiver what the owner
-- switched on (photos on by default; edit_others, invite and settings off).
create or replace function weehours.can(p_perm text) returns boolean
language sql stable security definer set search_path = weehours, extensions as $$
  select coalesce((
    select case when m.role in ('owner', 'parent') then true
                else coalesce((m.perms->>p_perm)::boolean, p_perm = 'photos') end
    from weehours.members m where m.user_id = auth.uid() limit 1), false)
$$;

alter table weehours.households enable row level security;
alter table weehours.babies enable row level security;
alter table weehours.members enable row level security;
alter table weehours.invites enable row level security;
alter table weehours.events enable row level security;
alter table weehours.captures enable row level security;
alter table weehours.entitlements enable row level security;
alter table weehours.access_tokens enable row level security;

create policy "members read household" on weehours.households for select using (id = weehours.my_household_id());
create policy "members read babies" on weehours.babies for select using (household_id = weehours.my_household_id());
create policy "members read members" on weehours.members for select using (household_id = weehours.my_household_id());
create policy "members read entitlement" on weehours.entitlements for select using (household_id = weehours.my_household_id());

create policy "members read events" on weehours.events for select using (household_id = weehours.my_household_id());
create policy "members append events" on weehours.events for insert
  with check (household_id = weehours.my_household_id());
-- no update / delete policies: the log is append-only for clients

-- Permissions on the log. A row someone may not write is skipped, not refused, so a phone's
-- outbox (which sends rows in batches) never jams on it. Everyone may log, finish a session
-- someone else started and fill in "needs details"; changing or undoing someone else's other
-- entries needs edit_others, adding photos needs photos. The Worker (service role) is not checked.
create or replace function weehours.events_permitted() returns trigger
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_target events; v_root_author uuid;
begin
  if auth.uid() is null then return new; end if;
  if new.type = 'photo' and not can('photos') then return null; end if;
  if new.supersedes is null or can('edit_others') then return new; end if;
  select * into v_target from events where id = new.supersedes and household_id = new.household_id;
  if not found then return new; end if;
  if new.type <> 'undo' and new.type = v_target.type
     and (coalesce((v_target.fields->>'ongoing')::boolean, false) or coalesce((v_target.fields->>'needs_details')::boolean, false)) then
    return new;
  end if;
  with recursive chain(id, supersedes, logged_by, depth) as (
    select id, supersedes, logged_by, 0 from events where id = new.supersedes
    union all
    select e.id, e.supersedes, e.logged_by, c.depth + 1 from events e join chain c on e.id = c.supersedes where c.depth < 64
  )
  select logged_by into v_root_author from chain order by depth desc limit 1;
  if v_root_author is distinct from auth.uid() then return null; end if;
  return new;
end $$;
create trigger events_permitted before insert on weehours.events for each row execute function weehours.events_permitted();

create policy "members read captures" on weehours.captures for select using (household_id = weehours.my_household_id());
create policy "members add captures" on weehours.captures for insert with check (household_id = weehours.my_household_id());
create policy "members process captures" on weehours.captures for update
  using (household_id = weehours.my_household_id()) with check (household_id = weehours.my_household_id());

create policy "own tokens" on weehours.access_tokens for select using (user_id = auth.uid());

-- ---------------------------------------------------------------- household rpc

create or replace function weehours.create_household(
  p_id uuid, p_name text, p_baby_id uuid, p_baby_name text, p_birth_date date, p_settings jsonb, p_display_name text
) returns uuid
language plpgsql security definer set search_path = weehours, extensions as $$
begin
  if auth.uid() is null then raise exception 'not signed in'; end if;
  if exists (select 1 from members where user_id = auth.uid()) then
    raise exception 'already in a household';
  end if;
  insert into households (id, name, settings) values (p_id, p_name, coalesce(p_settings, '{}'::jsonb));
  insert into babies (id, household_id, name, birth_date) values (p_baby_id, p_id, p_baby_name, p_birth_date);
  insert into members (household_id, user_id, display_name, role) values (p_id, auth.uid(), p_display_name, 'owner');
  insert into entitlements (household_id) values (p_id);
  return p_id;
end $$;

-- The first active child: what single-child app builds read and rename.
create or replace function weehours.first_baby(p_household uuid) returns uuid
language sql stable security definer set search_path = weehours, extensions as $$
  select id from babies where household_id = p_household
  order by archived_at is not null, position, created_at limit 1
$$;

-- Builds from before several children rename "the" baby: only the first child now.
create or replace function weehours.update_household(
  p_id uuid, p_name text, p_baby_name text, p_birth_date date, p_settings jsonb
) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_old jsonb; v_mine jsonb;
begin
  if p_id is distinct from my_household_id() then raise exception 'not a member'; end if;
  if not can('settings') then
    -- without the settings switch only your own entry under `caregivers` (your label) changes
    select settings into v_old from households where id = p_id;
    select c into v_mine from jsonb_array_elements(coalesce(p_settings->'caregivers', '[]'::jsonb)) c where lower(c->>'id') = auth.uid()::text limit 1;
    if v_mine is null then return; end if;
    update households set settings = jsonb_set(v_old, '{caregivers}', coalesce((
      select jsonb_agg(c) from jsonb_array_elements(coalesce(v_old->'caregivers', '[]'::jsonb)) c where lower(c->>'id') <> auth.uid()::text), '[]'::jsonb) || jsonb_build_array(v_mine))
    where id = p_id;
    return;
  end if;
  update households set name = p_name, settings = p_settings - 'babies' where id = p_id;
  update babies set name = p_baby_name, birth_date = p_birth_date where id = first_baby(p_id);
end $$;

-- Adds or updates the household's children (the app's `Baby` JSON: id, name, birth_date, position,
-- archived, plus per-child settings). Children left out are kept; use `delete_baby` to remove one.
create or replace function weehours.save_babies(p_babies jsonb) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_household uuid := my_household_id(); b jsonb;
begin
  if v_household is null then raise exception 'no household'; end if;
  if not can('settings') then return; end if;   -- apps save children with every settings save: skip, don't fail
  for b in select * from jsonb_array_elements(p_babies) loop
    insert into babies as x (id, household_id, name, birth_date, settings, position, archived_at)
    values ((b->>'id')::uuid, v_household, coalesce(nullif(trim(b->>'name'), ''), 'Baby'), (b->>'birth_date')::date,
            b - 'id' - 'name' - 'birth_date' - 'position' - 'archived', coalesce((b->>'position')::int, 0),
            case when (b->>'archived')::boolean then now() end)
    on conflict (id) do update set
      name = excluded.name, birth_date = excluded.birth_date, settings = excluded.settings, position = excluded.position,
      archived_at = case when excluded.archived_at is null then null else coalesce(x.archived_at, excluded.archived_at) end
    where x.household_id = v_household;
  end loop;
end $$;

-- Permanently deletes a child and their entries and captures from the household. Refuses to delete
-- the household's last active child so at least one active child always remains.
create or replace function weehours.delete_baby(p_id uuid) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
declare
  v_household uuid := my_household_id();
  v_fallback uuid;
begin
  if v_household is null then raise exception 'no household'; end if;
  if not can('settings') then raise exception 'not allowed'; end if;
  if not exists (select 1 from babies where id = p_id and household_id = v_household) then
    return;
  end if;
  select id into v_fallback from babies
  where household_id = v_household and id <> p_id and archived_at is null
  order by position, created_at limit 1;
  if v_fallback is null then
    raise exception 'cannot delete the last active child';
  end if;
  -- Household-wide system entries (duty, shift notes, duplicate resolutions) carry the first child's
  -- baby_id only because the column is non-null: move them to a remaining child instead of dropping them.
  update events set baby_id = v_fallback
  where household_id = v_household and baby_id = p_id
    and (type in ('duty', 'resolve', 'settings')
         or (type = 'note' and coalesce((fields->>'shift_note')::boolean, false)));
  delete from events where household_id = v_household and baby_id = p_id;
  delete from captures where household_id = v_household and baby_id = p_id;
  delete from babies where household_id = v_household and id = p_id;
end $$;

-- The household as the app's `Household` JSON: saved settings plus live members and children.
-- `baby_id`, `baby_name` and `birth_date` are the first active child, for single-child builds.
create or replace function weehours.my_household() returns jsonb
language sql stable security definer set search_path = weehours, extensions as $$
  select (h.settings - 'babies')
    || jsonb_build_object(
      'id', h.id, 'name', h.name,
      'baby_id', b.id, 'baby_name', b.name, 'birth_date', b.birth_date,
      'babies', (
        select jsonb_agg(c.settings || jsonb_build_object('id', c.id, 'name', c.name, 'birth_date', c.birth_date,
                                                          'position', c.position, 'archived', c.archived_at is not null)
                         order by c.position, c.created_at)
        from babies c where c.household_id = h.id),
      -- the iPhone writes ids in upper case (Swift's UUID), Postgres in lower case: compare lower-cased
      'caregivers', coalesce((
        select jsonb_agg(
          coalesce((select c from jsonb_array_elements(h.settings->'caregivers') c where lower(c->>'id') = m.user_id::text), '{}'::jsonb)
          || jsonb_build_object('id', m.user_id, 'name', m.display_name, 'access', m.role, 'perms', m.perms, 'avatar', m.avatar)
          order by m.role <> 'owner', m.joined_at
        ) from members m where m.household_id = h.id), '[]'::jsonb))
  from households h join babies b on b.id = weehours.first_baby(h.id)
  where h.id = my_household_id()
  limit 1
$$;

-- An invite code for someone to join as a parent or a caregiver (with the caregiver's switches).
-- Needs the invite switch; a caregiver may only invite caregivers with the default switches.
create or replace function weehours.create_invite(p_role text default 'parent', p_perms jsonb default '{}'::jsonb) returns text
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_code text; v_role text := coalesce(p_role, 'parent');
begin
  if my_household_id() is null then raise exception 'no household'; end if;
  if not can('invite') then raise exception 'not allowed'; end if;
  if my_role() = 'caregiver' and (v_role <> 'caregiver' or coalesce(p_perms, '{}'::jsonb) <> '{}'::jsonb) then raise exception 'not allowed'; end if;
  v_code := upper(substr(encode(gen_random_bytes(6), 'hex'), 1, 8));
  insert into invites (code, household_id, created_by, role, perms)
  values (v_code, my_household_id(), auth.uid(), v_role, case when v_role = 'caregiver' then coalesce(p_perms, '{}'::jsonb) else '{}'::jsonb end);
  return v_code;
end $$;

-- The owner sets someone's role and, for a caregiver, their switches (edit_others, photos, invite, settings).
create or replace function weehours.set_member(p_user uuid, p_role text, p_perms jsonb default '{}'::jsonb) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
begin
  if my_role() is distinct from 'owner' then raise exception 'only the owner can change roles'; end if;
  if p_user = auth.uid() then raise exception 'hand ownership to someone else instead'; end if;
  if p_role not in ('parent', 'caregiver') then raise exception 'unknown role'; end if;
  update members set role = p_role, perms = case when p_role = 'caregiver' then coalesce(p_perms, '{}'::jsonb) else '{}'::jsonb end
  where household_id = my_household_id() and user_id = p_user;
end $$;

-- The owner makes someone else the owner and becomes a parent.
create or replace function weehours.transfer_ownership(p_user uuid) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_household uuid := my_household_id();
begin
  if my_role() is distinct from 'owner' then raise exception 'only the owner can do this'; end if;
  if not exists (select 1 from members where household_id = v_household and user_id = p_user and user_id <> auth.uid()) then
    raise exception 'not a member';
  end if;
  update members set role = 'parent', perms = '{}'::jsonb where household_id = v_household and user_id = auth.uid();
  update members set role = 'owner', perms = '{}'::jsonb where household_id = v_household and user_id = p_user;
end $$;

-- The owner removes someone from the household; their caregiver passes and MCP tokens for it stop working.
create or replace function weehours.remove_member(p_user uuid) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_household uuid := my_household_id();
begin
  if my_role() is distinct from 'owner' then raise exception 'only the owner can remove people'; end if;
  if p_user = auth.uid() then raise exception 'the owner cannot remove themselves'; end if;
  delete from access_tokens where household_id = v_household and user_id = p_user;
  delete from members where household_id = v_household and user_id = p_user;
end $$;

-- Your avatar (a premade one's key, or null), or anyone's when you're the owner.
create or replace function weehours.set_avatar(p_user uuid, p_avatar text) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
begin
  if p_user <> auth.uid() and my_role() is distinct from 'owner' then raise exception 'not allowed'; end if;
  if p_avatar is not null and p_avatar !~ '^[a-z_]{1,24}$' then raise exception 'unknown avatar'; end if;
  update members set avatar = p_avatar where household_id = my_household_id() and user_id = p_user;
end $$;

-- Your name as your household sees it (Settings → Household → you).
create or replace function weehours.set_display_name(p_name text) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
begin
  if nullif(trim(p_name), '') is null then raise exception 'empty name'; end if;
  update members set display_name = trim(p_name) where user_id = auth.uid() and household_id = my_household_id();
end $$;

create or replace function weehours.join_household(p_code text, p_display_name text) returns uuid
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_invite invites;
begin
  select * into v_invite from invites where code = upper(p_code) and expires_at > now();
  if v_invite.household_id is null then raise exception 'invalid or expired invite'; end if;
  if my_role() = 'owner' and exists (select 1 from members where household_id = my_household_id() and user_id <> auth.uid()) then
    raise exception 'make someone else the owner of your household first';
  end if;
  delete from members where user_id = auth.uid();
  insert into members (household_id, user_id, display_name, role, perms)
  values (v_invite.household_id, auth.uid(), p_display_name, v_invite.role, v_invite.perms);
  return v_invite.household_id;
end $$;

-- The owner's one-tap delete of the whole household's data (cascades to events, captures, tokens).
-- Storage refuses direct deletes from storage.objects, so the owner's client removes the household's
-- files through the Storage API first. Anyone else just leaves: their membership and their tokens
-- for it go, the household's log stays.
create or replace function weehours.delete_household() returns void
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_household uuid := my_household_id();
begin
  if v_household is null then return; end if;
  if my_role() = 'owner' then
    delete from households where id = v_household;
  else
    delete from access_tokens where household_id = v_household and user_id = auth.uid();
    delete from members where household_id = v_household and user_id = auth.uid();
  end if;
end $$;

-- ---------------------------------------------------------------- billing (dummy store)

create or replace function weehours.my_entitlement() returns jsonb
language sql stable security definer set search_path = weehours, extensions as $$
  select to_jsonb(e) - 'household_id' - 'source' - 'updated_at' from entitlements e where household_id = my_household_id()
$$;

-- Former development stand-in (the client reported its own purchase). App Store purchases are now
-- verified by the Worker (services/web/src/worker/appstore.ts) into app_store_purchases and written
-- to entitlements with the service key, so clients may no longer call this.
create or replace function weehours.record_purchase(p_plan text, p_expires_at timestamptz) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
begin
  if my_household_id() is null then raise exception 'no household'; end if;
  insert into entitlements (household_id, plan, expires_at, updated_at)
  values (my_household_id(), p_plan, case when p_plan = 'lifetime' then null else p_expires_at end, now())
  on conflict (household_id) do update set plan = excluded.plan, expires_at = excluded.expires_at, updated_at = now();
end $$;

revoke execute on function weehours.record_purchase(text, timestamptz) from public, anon, authenticated;
grant execute on function weehours.record_purchase(text, timestamptz) to service_role;

-- Wee Hours Pro bought in the iPhone app (docs/decisions.md "Wee Hours Pro"): one row per original
-- transaction, verified by the Worker; the household's entitlement is its best active purchase.
create table weehours.app_store_purchases (
  original_transaction_id text primary key,
  household_id uuid not null references weehours.households(id) on delete cascade,
  user_id uuid not null,
  product_id text not null,
  plan text not null check (plan in ('monthly', 'yearly', 'lifetime')),
  environment text not null,
  transaction_id text not null,
  expires_at timestamptz,
  revoked_at timestamptz,
  signed_at timestamptz not null,
  updated_at timestamptz not null default now()
);
create index app_store_purchases_household on weehours.app_store_purchases(household_id);
alter table weehours.app_store_purchases enable row level security;

-- App Store Server Notifications already handled (Apple retries until it gets a 2xx).
create table weehours.app_store_notifications (
  id text primary key,
  type text not null,
  received_at timestamptz not null default now()
);
alter table weehours.app_store_notifications enable row level security;

-- ---------------------------------------------------------------- access tokens

create or replace function weehours.create_access_token(p_name text, p_scope text) returns text
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_token text;
begin
  if my_household_id() is null then raise exception 'no household'; end if;
  if p_name like 'pass:%' and not can('invite') then raise exception 'not allowed'; end if;   -- caregiver passes
  v_token := 'wh_' || encode(gen_random_bytes(24), 'hex');
  insert into access_tokens (user_id, household_id, name, scope, token_hash)
  values (auth.uid(), my_household_id(), p_name, p_scope, encode(digest(v_token, 'sha256'), 'hex'));
  return v_token;   -- shown once
end $$;

create or replace function weehours.revoke_access_token(p_id uuid) returns void
language sql security definer set search_path = weehours, extensions as $$
  update access_tokens set revoked_at = now() where id = p_id and user_id = auth.uid()
$$;

-- Renames one of your agent access tokens (glasses and caregiver passes use reserved prefixes).
create or replace function weehours.rename_access_token(p_id uuid, p_name text) returns void
language plpgsql security definer set search_path = weehours, extensions as $$
declare v_name text := nullif(trim(p_name), '');
begin
  if v_name is null then raise exception 'empty name'; end if;
  if char_length(v_name) > 60 then raise exception 'name too long'; end if;
  if v_name like 'glasses:%' or v_name like 'pass:%' then raise exception 'invalid name'; end if;
  update access_tokens set name = v_name
  where id = p_id and user_id = auth.uid()
    and name not like 'glasses:%' and name not like 'pass:%';
end $$;

-- Deletes one of your revoked tokens; a live one has to be revoked first.
create or replace function weehours.delete_access_token(p_id uuid) returns void
language sql security definer set search_path = weehours, extensions as $$
  delete from access_tokens where id = p_id and user_id = auth.uid() and revoked_at is not null
$$;

-- Used by the MCP edge function (service role) to resolve a bearer token.
create or replace function weehours.resolve_access_token(p_token text) returns table (user_id uuid, household_id uuid, scope text)
language plpgsql security definer set search_path = weehours, extensions as $$
begin
  return query
    update access_tokens t set last_used_at = now()
    where t.token_hash = encode(digest(p_token, 'sha256'), 'hex') and t.revoked_at is null
    returning t.user_id, t.household_id, t.scope;
end $$;
revoke execute on function weehours.resolve_access_token(text) from public, anon, authenticated;
-- Functions in a new schema have no Supabase default grants: only service_role (the Worker) may call this.
grant execute on function weehours.resolve_access_token(text) to service_role;

-- ---------------------------------------------------------------- privileges
grant select, insert, update, delete on all tables in schema weehours to authenticated, service_role;

-- ---------------------------------------------------------------- realtime
-- Phones and glasses subscribe to new events and captures. (Declared here, not hand-written in the
-- migration: the diff tool tracks publications and would otherwise generate drops.)
alter publication supabase_realtime add table weehours.events;
alter publication supabase_realtime add table weehours.captures;
