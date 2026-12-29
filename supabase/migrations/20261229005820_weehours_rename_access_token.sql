SET local check_function_bodies = off;

CREATE OR REPLACE FUNCTION weehours.rename_access_token (
  p_id   uuid,
  p_name text
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'weehours', 'extensions'
  AS $function$
declare v_name text := nullif(trim(p_name), '');
begin
  if v_name is null then raise exception 'empty name'; end if;
  if char_length(v_name) > 60 then raise exception 'name too long'; end if;
  if v_name like 'glasses:%' or v_name like 'pass:%' then raise exception 'invalid name'; end if;
  update access_tokens set name = v_name
  where id = p_id and user_id = auth.uid()
    and name not like 'glasses:%' and name not like 'pass:%';
end $function$;
