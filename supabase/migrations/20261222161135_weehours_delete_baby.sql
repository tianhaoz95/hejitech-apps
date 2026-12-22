SET local check_function_bodies = off;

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
