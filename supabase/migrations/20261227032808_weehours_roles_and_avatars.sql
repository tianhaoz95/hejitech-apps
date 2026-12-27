SET local check_function_bodies = off;

ALTER TABLE "weehours"."members"
  DROP CONSTRAINT "members_role_check";

DROP FUNCTION "weehours"."create_invite"();

ALTER TABLE "weehours"."invites"
  ADD COLUMN "role" text NOT NULL DEFAULT 'parent'::text;

ALTER TABLE "weehours"."invites"
  ADD COLUMN "perms" jsonb NOT NULL DEFAULT '{}'::jsonb;

ALTER TABLE "weehours"."members"
  ADD COLUMN "perms" jsonb NOT NULL DEFAULT '{}'::jsonb;

ALTER TABLE "weehours"."members"
  ADD COLUMN "avatar" text;

CREATE OR REPLACE FUNCTION weehours.can (
  p_perm text
)
  RETURNS boolean
  LANGUAGE sql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
  select coalesce((
    select case when m.role in ('owner', 'parent') then true
                else coalesce((m.perms->>p_perm)::boolean, p_perm = 'photos') end
    from weehours.members m where m.user_id = auth.uid() limit 1), false)
$function$;

CREATE OR REPLACE FUNCTION weehours.create_access_token (
  p_name  text,
  p_scope text
)
  RETURNS text
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
declare v_token text;
begin
  if my_household_id() is null then raise exception 'no household'; end if;
  if p_name like 'pass:%' and not can('invite') then raise exception 'not allowed'; end if;   -- caregiver passes
  v_token := 'wh_' || encode(gen_random_bytes(24), 'hex');
  insert into access_tokens (user_id, household_id, name, scope, token_hash)
  values (auth.uid(), my_household_id(), p_name, p_scope, encode(digest(v_token, 'sha256'), 'hex'));
  return v_token;   -- shown once
end $function$;

CREATE OR REPLACE FUNCTION weehours.create_household (
  p_id           uuid,
  p_name         text,
  p_baby_id      uuid,
  p_baby_name    text,
  p_birth_date   date,
  p_settings     jsonb,
  p_display_name text
)
  RETURNS uuid
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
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
end $function$;

CREATE OR REPLACE FUNCTION weehours.create_invite (
  p_role  text  DEFAULT 'parent'::text,
  p_perms jsonb DEFAULT '{}'::jsonb
)
  RETURNS text
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
declare v_code text; v_role text := coalesce(p_role, 'parent');
begin
  if my_household_id() is null then raise exception 'no household'; end if;
  if not can('invite') then raise exception 'not allowed'; end if;
  if my_role() = 'caregiver' and (v_role <> 'caregiver' or coalesce(p_perms, '{}'::jsonb) <> '{}'::jsonb) then raise exception 'not allowed'; end if;
  v_code := upper(substr(encode(gen_random_bytes(6), 'hex'), 1, 8));
  insert into invites (code, household_id, created_by, role, perms)
  values (v_code, my_household_id(), auth.uid(), v_role, case when v_role = 'caregiver' then coalesce(p_perms, '{}'::jsonb) else '{}'::jsonb end);
  return v_code;
end $function$;

CREATE OR REPLACE FUNCTION weehours.delete_baby (
  p_id uuid
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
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
end $function$;

CREATE OR REPLACE FUNCTION weehours.delete_household()
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
declare v_household uuid := my_household_id();
begin
  if v_household is null then return; end if;
  if my_role() = 'owner' then
    delete from households where id = v_household;
  else
    delete from access_tokens where household_id = v_household and user_id = auth.uid();
    delete from members where household_id = v_household and user_id = auth.uid();
  end if;
end $function$;

CREATE OR REPLACE FUNCTION weehours.events_permitted()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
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
end $function$;

CREATE OR REPLACE FUNCTION weehours.join_household (
  p_code         text,
  p_display_name text
)
  RETURNS uuid
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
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
end $function$;

CREATE OR REPLACE FUNCTION weehours.my_household()
  RETURNS jsonb
  LANGUAGE sql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
  select (h.settings - 'babies')
    || jsonb_build_object(
      'id', h.id, 'name', h.name,
      'baby_id', b.id, 'baby_name', b.name, 'birth_date', b.birth_date,
      'babies', (
        select jsonb_agg(c.settings || jsonb_build_object('id', c.id, 'name', c.name, 'birth_date', c.birth_date,
                                                          'position', c.position, 'archived', c.archived_at is not null)
                         order by c.position, c.created_at)
        from babies c where c.household_id = h.id),
      'caregivers', coalesce((
        select jsonb_agg(
          coalesce((select c from jsonb_array_elements(h.settings->'caregivers') c where c->>'id' = m.user_id::text), '{}'::jsonb)
          || jsonb_build_object('id', m.user_id, 'name', m.display_name, 'access', m.role, 'perms', m.perms, 'avatar', m.avatar)
          order by m.role <> 'owner', m.joined_at
        ) from members m where m.household_id = h.id), '[]'::jsonb))
  from households h join babies b on b.id = weehours.first_baby(h.id)
  where h.id = my_household_id()
  limit 1
$function$;

CREATE OR REPLACE FUNCTION weehours.my_role()
  RETURNS text
  LANGUAGE sql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
  select role from weehours.members where user_id = auth.uid() limit 1
$function$;

CREATE OR REPLACE FUNCTION weehours.remove_member (
  p_user uuid
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
declare v_household uuid := my_household_id();
begin
  if my_role() is distinct from 'owner' then raise exception 'only the owner can remove people'; end if;
  if p_user = auth.uid() then raise exception 'the owner cannot remove themselves'; end if;
  delete from access_tokens where household_id = v_household and user_id = p_user;
  delete from members where household_id = v_household and user_id = p_user;
end $function$;

CREATE OR REPLACE FUNCTION weehours.save_babies (
  p_babies jsonb
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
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
end $function$;

CREATE OR REPLACE FUNCTION weehours.set_avatar (
  p_user   uuid,
  p_avatar text
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
begin
  if p_user <> auth.uid() and my_role() is distinct from 'owner' then raise exception 'not allowed'; end if;
  if p_avatar is not null and p_avatar !~ '^[a-z_]{1,24}$' then raise exception 'unknown avatar'; end if;
  update members set avatar = p_avatar where household_id = my_household_id() and user_id = p_user;
end $function$;

CREATE OR REPLACE FUNCTION weehours.set_member (
  p_user  uuid,
  p_role  text,
  p_perms jsonb DEFAULT '{}'::jsonb
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
begin
  if my_role() is distinct from 'owner' then raise exception 'only the owner can change roles'; end if;
  if p_user = auth.uid() then raise exception 'hand ownership to someone else instead'; end if;
  if p_role not in ('parent', 'caregiver') then raise exception 'unknown role'; end if;
  update members set role = p_role, perms = case when p_role = 'caregiver' then coalesce(p_perms, '{}'::jsonb) else '{}'::jsonb end
  where household_id = my_household_id() and user_id = p_user;
end $function$;

CREATE OR REPLACE FUNCTION weehours.transfer_ownership (
  p_user uuid
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
declare v_household uuid := my_household_id();
begin
  if my_role() is distinct from 'owner' then raise exception 'only the owner can do this'; end if;
  if not exists (select 1 from members where household_id = v_household and user_id = p_user and user_id <> auth.uid()) then
    raise exception 'not a member';
  end if;
  update members set role = 'parent', perms = '{}'::jsonb where household_id = v_household and user_id = auth.uid();
  update members set role = 'owner', perms = '{}'::jsonb where household_id = v_household and user_id = p_user;
end $function$;

CREATE OR REPLACE FUNCTION weehours.update_household (
  p_id         uuid,
  p_name       text,
  p_baby_name  text,
  p_birth_date date,
  p_settings   jsonb
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
declare v_old jsonb; v_mine jsonb;
begin
  if p_id is distinct from my_household_id() then raise exception 'not a member'; end if;
  if not can('settings') then
    -- without the settings switch only your own entry under `caregivers` (your label) changes
    select settings into v_old from households where id = p_id;
    select c into v_mine from jsonb_array_elements(coalesce(p_settings->'caregivers', '[]'::jsonb)) c where c->>'id' = auth.uid()::text limit 1;
    if v_mine is null then return; end if;
    update households set settings = jsonb_set(v_old, '{caregivers}', coalesce((
      select jsonb_agg(c) from jsonb_array_elements(coalesce(v_old->'caregivers', '[]'::jsonb)) c where c->>'id' <> auth.uid()::text), '[]'::jsonb) || jsonb_build_array(v_mine))
    where id = p_id;
    return;
  end if;
  update households set name = p_name, settings = p_settings - 'babies' where id = p_id;
  update babies set name = p_baby_name, birth_date = p_birth_date where id = first_baby(p_id);
end $function$;

ALTER TABLE "weehours"."invites"
  ADD CONSTRAINT "invites_role_check" CHECK ((role = ANY (ARRAY['parent'::text, 'caregiver'::text])));

ALTER TABLE "weehours"."members"
  ADD CONSTRAINT "members_role_check" CHECK ((role = ANY (ARRAY['owner'::text, 'parent'::text, 'caregiver'::text])));

CREATE UNIQUE INDEX members_one_owner ON weehours.members USING btree (household_id)
  WHERE (ROLE = 'owner'::text);

CREATE TRIGGER events_permitted
  BEFORE INSERT ON weehours.events
  FOR EACH ROW
  EXECUTE FUNCTION weehours.events_permitted();

-- ---------------------------------------------------------------- by hand: data and storage
-- Every existing household gets an owner: its earliest member (who created it). Everyone else stays a parent.
update weehours.members m set role = 'owner'
from (
  select distinct on (household_id) household_id, user_id from weehours.members order by household_id, joined_at, user_id
) first
where m.household_id = first.household_id and m.user_id = first.user_id
  and not exists (select 1 from weehours.members o where o.household_id = m.household_id and o.role = 'owner');

-- Photos (<household>/photos/…): adding one needs the photos switch; deleting one needs to be its
-- uploader or have edit_others. Capture audio stays open to every member (any phone processes it).
drop policy if exists "weehours: household audio write" on storage.objects;
drop policy if exists "weehours: household audio delete" on storage.objects;
create policy "weehours: household audio write" on storage.objects for insert
  with check (bucket_id = 'weehours' and (storage.foldername(name))[1] = weehours.my_household_id()::text
              and ((storage.foldername(name))[2] is distinct from 'photos' or weehours.can('photos')));
create policy "weehours: household audio delete" on storage.objects for delete
  using (bucket_id = 'weehours' and (storage.foldername(name))[1] = weehours.my_household_id()::text
         and ((storage.foldername(name))[2] is distinct from 'photos' or owner_id = auth.uid()::text or weehours.can('edit_others')));
