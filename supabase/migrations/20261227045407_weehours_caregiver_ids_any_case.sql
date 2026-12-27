SET local check_function_bodies = off;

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
$function$;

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
    select c into v_mine from jsonb_array_elements(coalesce(p_settings->'caregivers', '[]'::jsonb)) c where lower(c->>'id') = auth.uid()::text limit 1;
    if v_mine is null then return; end if;
    update households set settings = jsonb_set(v_old, '{caregivers}', coalesce((
      select jsonb_agg(c) from jsonb_array_elements(coalesce(v_old->'caregivers', '[]'::jsonb)) c where lower(c->>'id') <> auth.uid()::text), '[]'::jsonb) || jsonb_build_array(v_mine))
    where id = p_id;
    return;
  end if;
  update households set name = p_name, settings = p_settings - 'babies' where id = p_id;
  update babies set name = p_baby_name, birth_date = p_birth_date where id = first_baby(p_id);
end $function$;
