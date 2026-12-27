SET local check_function_bodies = off;

CREATE EXTENSION IF NOT EXISTS "pgcrypto" WITH SCHEMA "extensions";
CREATE EXTENSION IF NOT EXISTS "pg_net" WITH SCHEMA "extensions";

CREATE SCHEMA "feedbackkit";

CREATE TABLE "feedbackkit"."access_tokens" (
  "id"           uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "project_id"   uuid                     NOT NULL,
  "name"         text                     NOT NULL,
  "token_hash"   text                     NOT NULL,
  "token_prefix" text                     NOT NULL,
  "scopes"       text[]                   NOT NULL,
  "expires_at"   timestamp with time zone,
  "parent_id"    uuid,
  "feedback_id"  uuid,
  "feedback_ids" uuid[],
  "created_by"   uuid,
  "created_at"   timestamp with time zone NOT NULL DEFAULT now(),
  "last_used_at" timestamp with time zone,
  "revoked_at"   timestamp with time zone,
  CONSTRAINT "access_tokens_check" CHECK (((parent_id IS NULL) OR ((feedback_id IS NOT NULL) AND (expires_at IS NOT NULL)))),
  CONSTRAINT "access_tokens_pkey" PRIMARY KEY (id),
  CONSTRAINT "access_tokens_scopes_check"
    CHECK
    (((cardinality(scopes) > 0) AND (scopes <@ ARRAY['releases:write'::text, 'feedback:read'::text, 'feedback:write'::text, 'reporter:ask'::text, 'previews:write'::text,
    'tokens:issue'::text]))),
  CONSTRAINT "access_tokens_token_hash_key" UNIQUE (token_hash)
);

ALTER TABLE "feedbackkit"."access_tokens"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."analytics_events" (
  "id"              bigint                   GENERATED ALWAYS AS IDENTITY NOT NULL,
  "created_at"      timestamp with time zone NOT NULL DEFAULT now(),
  "user_id"         uuid,
  "organization_id" uuid,
  "session_id"      text,
  "name"            text                     NOT NULL,
  "path"            text,
  "properties"      jsonb                    NOT NULL DEFAULT '{}'::jsonb,
  CONSTRAINT "analytics_events_name_check" CHECK ((name ~ '^[a-z][a-z0-9_]{0,63}$'::text)),
  CONSTRAINT "analytics_events_path_check" CHECK ((char_length(path) <= 300)),
  CONSTRAINT "analytics_events_pkey" PRIMARY KEY (id),
  CONSTRAINT "analytics_events_properties_check" CHECK ((pg_column_size(properties) <= 2048)),
  CONSTRAINT "analytics_events_session_id_check" CHECK ((char_length(session_id) <= 64))
);

ALTER TABLE "feedbackkit"."analytics_events"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."cli_sessions" (
  "id"         uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "user_id"    uuid                     NOT NULL,
  "session_id" uuid,
  "label"      text                     NOT NULL DEFAULT 'CLI'::text,
  "created_at" timestamp with time zone NOT NULL DEFAULT now(),
  "revoked_at" timestamp with time zone,
  CONSTRAINT "cli_sessions_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."cli_sessions"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."feedback_events" (
  "id"                  uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "feedback_id"         uuid                     NOT NULL,
  "project_id"          uuid                     NOT NULL,
  "kind"                text                     NOT NULL,
  "actor_type"          text                     NOT NULL,
  "actor_user_id"       uuid,
  "actor_label"         text,
  "body"                text,
  "data"                jsonb                    NOT NULL DEFAULT '{}'::jsonb,
  "visible_to_reporter" boolean                  NOT NULL DEFAULT false,
  "created_at"          timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "feedback_events_actor_type_check" CHECK ((actor_type = ANY (ARRAY['user'::text, 'agent'::text, 'reporter'::text, 'system'::text, 'github'::text]))),
  CONSTRAINT "feedback_events_kind_check"
    CHECK
    ((kind = ANY (ARRAY['comment'::text, 'question'::text, 'reporter_reply'::text, 'claimed'::text, 'dispatched'::text, 'pr_opened'::text, 'pr_merged'::text, 'pr_closed'::text,
    'fix_committed'::text, 'shipped'::text, 'verified'::text, 'reopened'::text, 'status_changed'::text, 'after_screenshot'::text, 'promoted'::text]))),
  CONSTRAINT "feedback_events_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."feedback_events"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."feedback_items" (
  "id"                        uuid  NOT NULL DEFAULT gen_random_uuid(),
  "project_id"                uuid  NOT NULL,
  "text"                      text  NOT NULL,
  "screenshot_raw_path"       text,
  "screenshot_annotated_path" text,
  "annotations"               jsonb NOT NULL DEFAULT '[]'::jsonb,
  "environment"               jsonb NOT NULL DEFAULT '{}'::jsonb,
  CONSTRAINT "feedback_items_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."feedback_items"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."feedback_watchers" (
  "feedback_id" uuid                     NOT NULL,
  "user_id"     uuid                     NOT NULL,
  "created_at"  timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "feedback_watchers_pkey" PRIMARY KEY (feedback_id, user_id)
);

ALTER TABLE "feedbackkit"."feedback_watchers"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."github_user_tokens" (
  "user_id"                  uuid                     NOT NULL,
  "github_login"             text,
  "access_token"             text                     NOT NULL,
  "access_token_expires_at"  timestamp with time zone,
  "refresh_token"            text,
  "refresh_token_expires_at" timestamp with time zone,
  "updated_at"               timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "github_user_tokens_pkey" PRIMARY KEY (user_id)
);

ALTER TABLE "feedbackkit"."github_user_tokens"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."memberships" (
  "id"              uuid NOT NULL DEFAULT gen_random_uuid(),
  "organization_id" uuid NOT NULL,
  "user_id"         uuid NOT NULL,
  CONSTRAINT "memberships_organization_id_user_id_key" UNIQUE (organization_id, user_id),
  CONSTRAINT "memberships_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."memberships"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."notification_preferences" (
  "user_id"      uuid                     NOT NULL,
  "muted_kinds"  text[]                   NOT NULL DEFAULT '{}'::text[],
  "push_enabled" boolean                  NOT NULL DEFAULT true,
  "updated_at"   timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "notification_preferences_pkey" PRIMARY KEY (user_id)
);

ALTER TABLE "feedbackkit"."notification_preferences"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."notifications" (
  "id"              uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "user_id"         uuid                     NOT NULL,
  "organization_id" uuid                     NOT NULL,
  "project_id"      uuid,
  "feedback_id"     uuid,
  "kind"            text                     NOT NULL,
  "title"           text                     NOT NULL,
  "body"            text,
  "data"            jsonb                    NOT NULL DEFAULT '{}'::jsonb,
  "created_at"      timestamp with time zone NOT NULL DEFAULT now(),
  "read_at"         timestamp with time zone,
  CONSTRAINT "notifications_kind_check"
    CHECK
    ((kind = ANY (ARRAY['new_feedback'::text, 'reporter_reply'::text, 'reopened'::text, 'verified'::text, 'fix_merged'::text, 'member_joined'::text, 'watched_update'::text]))),
  CONSTRAINT "notifications_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."notifications"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."organization_billing" (
  "organization_id" uuid NOT NULL,
  CONSTRAINT "organization_billing_pkey" PRIMARY KEY (organization_id)
);

ALTER TABLE "feedbackkit"."organization_billing"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."organization_invitations" (
  "id"              uuid NOT NULL DEFAULT gen_random_uuid(),
  "organization_id" uuid NOT NULL,
  "email"           text,
  CONSTRAINT "organization_invitations_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."organization_invitations"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."organizations" (
  "id"         uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "name"       text                     NOT NULL,
  "created_by" uuid,
  "created_at" timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "organizations_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."organizations"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."products" (
  "id"          uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "project_id"  uuid                     NOT NULL,
  "key"         text                     NOT NULL,
  "name"        text                     NOT NULL,
  "description" text                     NOT NULL DEFAULT ''::text,
  "is_default"  boolean                  NOT NULL DEFAULT false,
  "created_at"  timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "products_pkey" PRIMARY KEY (id),
  CONSTRAINT "products_project_id_key_key" UNIQUE (project_id, key)
);

ALTER TABLE "feedbackkit"."products"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."projects" (
  "id"                     uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "organization_id"        uuid                     NOT NULL,
  "name"                   text                     NOT NULL,
  "project_key"            text                     NOT NULL DEFAULT ('pk_'::text || encode(extensions.gen_random_bytes(18), 'hex'::text)),
  "created_at"             timestamp with time zone NOT NULL DEFAULT now(),
  "github_repo"            text,
  "github_installation_id" bigint,
  "allowed_origins"        text[]                   NOT NULL DEFAULT '{}'::text[],
  "dispatch_labels"        text[]                   NOT NULL DEFAULT '{}'::text[],
  "dispatch_comment"       text,
  "dispatch_copilot"       boolean                  NOT NULL DEFAULT false,
  "delivery_mode"          text                     NOT NULL DEFAULT 'batch'::text,
  CONSTRAINT "projects_delivery_mode_check" CHECK ((delivery_mode = ANY (ARRAY['batch'::text, 'branch'::text]))),
  CONSTRAINT "projects_pkey" PRIMARY KEY (id),
  CONSTRAINT "projects_project_key_key" UNIQUE (project_key)
);

ALTER TABLE "feedbackkit"."projects"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."prompt_templates" (
  "id"            uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "project_id"    uuid                     NOT NULL,
  "template_text" text                     NOT NULL,
  "updated_at"    timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "prompt_templates_pkey" PRIMARY KEY (id),
  CONSTRAINT "prompt_templates_project_id_key" UNIQUE (project_id)
);

ALTER TABLE "feedbackkit"."prompt_templates"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."push_devices" (
  "id"           uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "user_id"      uuid                     NOT NULL,
  "token"        text                     NOT NULL,
  "platform"     text                     NOT NULL DEFAULT 'ios'::text,
  "environment"  text                     NOT NULL DEFAULT 'production'::text,
  "bundle_id"    text,
  "created_at"   timestamp with time zone NOT NULL DEFAULT now(),
  "last_seen_at" timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "push_devices_environment_check" CHECK ((environment = ANY (ARRAY['sandbox'::text, 'production'::text]))),
  CONSTRAINT "push_devices_pkey" PRIMARY KEY (id),
  CONSTRAINT "push_devices_platform_check" CHECK ((platform = 'ios'::text)),
  CONSTRAINT "push_devices_token_key" UNIQUE (token)
);

ALTER TABLE "feedbackkit"."push_devices"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."releases" (
  "id"          uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "project_id"  uuid                     NOT NULL,
  "build"       text                     NOT NULL,
  "version"     text,
  "commit_sha"  text,
  "product_key" text,
  "channel"     text                     NOT NULL DEFAULT 'beta'::text,
  "source"      text                     NOT NULL DEFAULT 'cli'::text,
  "promoted_at" timestamp with time zone,
  "promoted_by" uuid,
  "pr_number"   integer,
  "created_by"  uuid,
  "created_at"  timestamp with time zone NOT NULL DEFAULT now(),
  CONSTRAINT "releases_channel_check" CHECK ((channel = ANY (ARRAY['beta'::text, 'production'::text, 'preview'::text]))),
  CONSTRAINT "releases_pkey" PRIMARY KEY (id),
  CONSTRAINT "releases_source_check" CHECK ((source = ANY (ARRAY['cli'::text, 'ci'::text])))
);

ALTER TABLE "feedbackkit"."releases"
  ENABLE ROW LEVEL SECURITY;

CREATE TYPE "feedbackkit"."billing_plan" AS ENUM (
  'free',
  'pro',
  'team',
  'indie'
);

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "plan" feedbackkit.billing_plan NOT NULL DEFAULT 'free'::feedbackkit.billing_plan;

CREATE TYPE "feedbackkit"."billing_status" AS ENUM (
  'none',
  'trialing',
  'active',
  'past_due',
  'canceled',
  'unpaid',
  'incomplete',
  'incomplete_expired'
);

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "status" feedbackkit.billing_status NOT NULL DEFAULT 'none'::feedbackkit.billing_status;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "stripe_customer_id" text;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "stripe_subscription_id" text;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "current_period_end" timestamp WITH time zone;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "cancel_at_period_end" boolean NOT NULL DEFAULT false;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "seats" integer;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "limits_exempt" boolean NOT NULL DEFAULT false;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "trial_ends_at" timestamp WITH time zone DEFAULT (now() + '14 days'::interval);

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "active_project_id" uuid;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "free_since" timestamp WITH time zone;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD COLUMN "updated_at" timestamp WITH time zone NOT NULL DEFAULT now();

CREATE TYPE "feedbackkit"."feedback_status" AS ENUM (
  'new',
  'in_progress',
  'backlog',
  'resolved',
  'wont_fix'
);

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "status" feedbackkit.feedback_status NOT NULL DEFAULT 'new'::feedbackkit.feedback_status;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "edited_prompt" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "created_at" timestamp WITH time zone NOT NULL DEFAULT now();

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "attachment_path" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "attachment_filename" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "attachment_mime_type" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "github_issue_url" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "github_issue_number" integer;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "is_archived" boolean NOT NULL DEFAULT false;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "products" jsonb NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "product_keys" text[] NOT NULL DEFAULT '{}'::text[];

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "logs" jsonb NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "received_at" timestamp WITH time zone NOT NULL DEFAULT now();

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "fix_stage" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "fix_pr_url" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "fix_pr_number" integer;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "fix_commit_sha" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "fix_summary" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "fixed_in_build" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "shipped_at" timestamp WITH time zone;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "verified_at" timestamp WITH time zone;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "reopen_count" integer NOT NULL DEFAULT 0;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "reporter_id" text;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "reporter" jsonb;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "notify_reporter" boolean;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "resolved_at" timestamp WITH time zone;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "locked" boolean NOT NULL DEFAULT false;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD COLUMN "media_expired_at" timestamp WITH time zone;

CREATE TYPE "feedbackkit"."membership_role" AS ENUM (
  'owner',
  'member'
);

ALTER TABLE "feedbackkit"."memberships"
  ADD COLUMN "role" feedbackkit.membership_role NOT NULL DEFAULT 'member'::feedbackkit.membership_role;

ALTER TABLE "feedbackkit"."memberships"
  ADD COLUMN "created_at" timestamp WITH time zone NOT NULL DEFAULT now();

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "role" feedbackkit.membership_role NOT NULL DEFAULT 'member'::feedbackkit.membership_role;

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "token" text NOT NULL DEFAULT ('fki_'::text || encode(extensions.gen_random_bytes(24), 'hex'::text));

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "created_by" uuid;

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "created_at" timestamp WITH time zone NOT NULL DEFAULT now();

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "expires_at" timestamp WITH time zone NOT NULL DEFAULT (now() + '7 days'::interval);

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "accepted_at" timestamp WITH time zone;

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "accepted_by" uuid;

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD COLUMN "revoked_at" timestamp WITH time zone;

CREATE OR REPLACE FUNCTION feedbackkit.accept_invitation (
  p_token text
)
  RETURNS uuid
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.access_token_info()
  RETURNS jsonb
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.analytics_funnel (
  p_since timestamp with time zone DEFAULT (now() - '30 days'::interval)
)
  RETURNS jsonb
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.auth_organization_ids()
  RETURNS SETOF uuid
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return query select organization_id from feedbackkit.memberships where user_id = auth.uid();
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.auth_owner_organization_ids()
  RETURNS SETOF uuid
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return query select organization_id from feedbackkit.memberships where user_id = auth.uid() and role = 'owner';
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.compare_builds (
  a text,
  b text
)
  RETURNS integer
  LANGUAGE plpgsql
  IMMUTABLE
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.create_access_token (
  p_project_id uuid,
  p_name       text,
  p_scopes     text[],
  p_expires_at timestamp with time zone DEFAULT NULL::timestamp WITH time zone
)
  RETURNS text
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit', 'extensions'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.create_default_billing()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  insert into feedbackkit.organization_billing (organization_id) values (new.id);
  return new;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.create_default_prompt_template()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.create_invitation (
  p_org_id uuid,
  p_email  text                        DEFAULT NULL::text,
  p_role   feedbackkit.membership_role DEFAULT 'member'::feedbackkit.membership_role
)
  RETURNS feedbackkit.organization_invitations
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.create_organization (
  p_name text
)
  RETURNS uuid
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.create_release_token (
  p_project_id uuid,
  p_name       text
)
  RETURNS text
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit', 'extensions'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.delete_my_account()
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.delete_organization (
  p_org_id uuid
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  if not feedbackkit.is_org_owner(p_org_id) then
    raise exception 'only an owner can delete an organization' using errcode = '42501';
  end if;
  if (select count(*) from feedbackkit.memberships where user_id = auth.uid()) <= 1 then
    raise exception 'you can''t delete your only organization' using errcode = '22023';
  end if;
  delete from feedbackkit.organizations where id = p_org_id;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.disconnect_github_user()
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  delete from feedbackkit.github_user_tokens where user_id = auth.uid();
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.dispatch_push_notification()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit', 'extensions'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.enforce_invitation_limit()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.enforce_member_limit()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.enforce_project_limit()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.ensure_default_organization()
  RETURNS uuid
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.feedback_items_resolved_at()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.feedback_items_token_guard()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.feedback_snippet (
  p_text text
)
  RETURNS text
  LANGUAGE sql
  IMMUTABLE
  AS $function$
  select case
    when coalesce(trim(p_text), '') = '' then '(no description)'
    when length(trim(p_text)) > 120 then left(trim(p_text), 117) || '…'
    else trim(p_text)
  end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.free_media_to_expire (
  p_limit integer DEFAULT 200
)
  RETURNS TABLE (
    feedback_id uuid,
    paths       text[]
  )
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.get_invitation (
  p_token text
)
  RETURNS jsonb
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.github_user_connection()
  RETURNS TABLE (
    github_login text,
    connected_at timestamp with time zone,
    expired      boolean
  )
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return query
    select t.github_login,
           t.updated_at,
           coalesce(t.refresh_token_expires_at < now(), false)
    from feedbackkit.github_user_tokens t
    where t.user_id = auth.uid();
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.is_org_owner (
  p_org_id uuid
)
  RETURNS boolean
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return exists (
    select 1 from feedbackkit.memberships
    where organization_id = p_org_id and user_id = auth.uid() and role = 'owner'
  );
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.issue_access_token (
  p_feedback_id  uuid,
  p_ttl_minutes  integer DEFAULT 60,
  p_name         text    DEFAULT NULL::text,
  p_feedback_ids uuid[]  DEFAULT NULL::uuid[]
)
  RETURNS text
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit', 'extensions'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.member_can_write (
  p_org_id uuid
)
  RETURNS boolean
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.member_can_write_project (
  p_project_id uuid
)
  RETURNS boolean
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return feedbackkit.member_can_write((select organization_id from feedbackkit.projects where id = p_project_id));
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.member_limit_message (
  p_org_id uuid,
  p_limit  integer
)
  RETURNS text
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  if feedbackkit.organization_plan(p_org_id) = 'free' then
    return 'The Free plan is for one person. Upgrade to Indie to work with up to '
      || feedbackkit.plan_limit('indie', 'members') || ' members.';
  end if;
  return 'The Indie plan includes ' || p_limit || ' members. For a larger team, email info@hejitechllc.com.';
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.my_sole_organization_storage_paths()
  RETURNS SETOF text
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.new_token_plaintext (
  p_prefix text
)
  RETURNS text
  LANGUAGE sql
  SET search_path TO 'feedbackkit', 'extensions'
  AS $function$
  select p_prefix || encode(extensions.gen_random_bytes(24), 'hex');
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.notify_feedback_event()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.notify_member_joined()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.notify_new_feedback()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.notify_org_members (
  p_org_id          uuid,
  p_project_id      uuid,
  p_feedback_id     uuid,
  p_kind            text,
  p_title           text,
  p_body            text,
  p_exclude_user_id uuid    DEFAULT NULL::uuid,
  p_owners_only     boolean DEFAULT false,
  p_data            jsonb   DEFAULT '{}'::jsonb
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.notify_watchers (
  e feedbackkit.feedback_events
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_free_since (
  p_org_id uuid
)
  RETURNS timestamp WITH time zone
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
declare
  v feedbackkit.organization_billing;
begin
  select * into v from feedbackkit.organization_billing where organization_id = p_org_id;
  return greatest(v.free_since, case when v.trial_ends_at <= now() then v.trial_ends_at end);
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_is_limited (
  p_org_id uuid
)
  RETURNS boolean
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return feedbackkit.organization_plan(p_org_id) = 'free';
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_limit (
  p_org_id uuid,
  p_name   text
)
  RETURNS integer
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return feedbackkit.plan_limit(feedbackkit.organization_plan(p_org_id), p_name);
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_members (
  p_org_id uuid
)
  RETURNS TABLE (
    user_id    uuid,
    role       feedbackkit.membership_role,
    joined_at  timestamp with time zone,
    email      text,
    full_name  text,
    user_name  text,
    avatar_url text
  )
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_paused_project_ids (
  p_org_id uuid
)
  RETURNS uuid[]
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_plan (
  p_org_id uuid
)
  RETURNS text
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_reports_this_month (
  p_org_id uuid
)
  RETURNS integer
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_storage_bytes (
  p_org_id uuid
)
  RETURNS bigint
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.organization_usage (
  p_org_id uuid
)
  RETURNS jsonb
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.plan_limit (
  p_name text
)
  RETURNS integer
  LANGUAGE sql
  IMMUTABLE
  AS $function$
  select feedbackkit.plan_limit('free', p_name);
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.plan_limit (
  p_plan text,
  p_name text
)
  RETURNS integer
  LANGUAGE sql
  IMMUTABLE
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.previews_to_expire (
  p_limit integer DEFAULT 200
)
  RETURNS TABLE (
    event_id uuid,
    path     text
  )
  LANGUAGE sql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.project_accepts_report (
  p_project_id uuid
)
  RETURNS boolean
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return true;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.project_is_paused (
  p_project_id uuid
)
  RETURNS boolean
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
declare
  v_org uuid;
begin
  select organization_id into v_org from feedbackkit.projects where id = p_project_id;
  return v_org is not null and p_project_id = any (feedbackkit.organization_paused_project_ids(v_org));
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.record_release (
  p_project_id   uuid,
  p_build        text,
  p_version      text,
  p_commit_sha   text,
  p_product_key  text,
  p_feedback_ids uuid[],
  p_actor_label  text   DEFAULT 'feedbackkit release'::text
)
  RETURNS SETOF uuid
  LANGUAGE plpgsql
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.record_release_system (
  p_project_id   uuid,
  p_build        text,
  p_version      text,
  p_commit_sha   text,
  p_product_key  text,
  p_channel      text,
  p_feedback_ids uuid[],
  p_actor_label  text
)
  RETURNS SETOF uuid
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.register_push_device (
  p_token       text,
  p_environment text DEFAULT 'production'::text,
  p_bundle_id   text DEFAULT NULL::text
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.remove_member (
  p_org_id  uuid,
  p_user_id uuid
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.report_admission (
  p_project_id uuid
)
  RETURNS jsonb
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.request_access_token()
  RETURNS feedbackkit.access_tokens
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit', 'extensions'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.revoke_invitation (
  p_invitation_id uuid
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.set_active_project (
  p_org_id     uuid,
  p_project_id uuid
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  if not feedbackkit.is_org_owner(p_org_id) then
    raise exception 'only an owner can choose the active project' using errcode = '42501';
  end if;
  if not exists (select 1 from feedbackkit.projects where id = p_project_id and organization_id = p_org_id) then
    raise exception 'that project is not in this organization' using errcode = '22023';
  end if;
  update feedbackkit.organization_billing set active_project_id = p_project_id where organization_id = p_org_id;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.stamp_free_since()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  AS $function$
begin
  if (old.plan::text <> 'free' or old.limits_exempt)
     and new.plan::text = 'free' and not new.limits_exempt then
    new.free_since := now();
  end if;
  return new;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.token_feedback()
  RETURNS uuid
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  return (feedbackkit.request_access_token()).feedback_id;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.token_feedback_ids()
  RETURNS uuid[]
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
declare
  v_row feedbackkit.access_tokens;
begin
  v_row := feedbackkit.request_access_token();
  if v_row.feedback_id is null then
    return null;
  end if;
  return coalesce(v_row.feedback_ids, array[v_row.feedback_id]);
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.token_project (
  p_scope text
)
  RETURNS uuid
  LANGUAGE plpgsql
  STABLE
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
declare
  v_row feedbackkit.access_tokens;
begin
  v_row := feedbackkit.request_access_token();
  if v_row.id is null or (p_scope is not null and not p_scope = any(v_row.scopes)) then
    return null;
  end if;
  return v_row.project_id;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.try_cast_uuid (
  value text
)
  RETURNS uuid
  LANGUAGE plpgsql
  IMMUTABLE
  AS $function$
begin
  return value::uuid;
exception when invalid_text_representation then
  return null;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.unlock_reports_on_upgrade()
  RETURNS TRIGGER
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  if feedbackkit.organization_plan(new.organization_id) <> 'free' then
    update feedbackkit.feedback_items set locked = false
    where locked and project_id in (select id from feedbackkit.projects where organization_id = new.organization_id);
  end if;
  return new;
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.unregister_push_device (
  p_token text
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
begin
  delete from feedbackkit.push_devices where token = lower(p_token) and user_id = auth.uid();
end;
$function$;

CREATE OR REPLACE FUNCTION feedbackkit.update_member_role (
  p_org_id  uuid,
  p_user_id uuid,
  p_role    feedbackkit.membership_role
)
  RETURNS void
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

ALTER TABLE "feedbackkit"."access_tokens"
  ADD CONSTRAINT "access_tokens_created_by_fkey" FOREIGN KEY (created_by) REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."access_tokens"
  ADD CONSTRAINT "access_tokens_parent_id_fkey" FOREIGN KEY (parent_id) REFERENCES feedbackkit.access_tokens(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."analytics_events"
  ADD CONSTRAINT "analytics_events_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."cli_sessions"
  ADD CONSTRAINT "cli_sessions_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."feedback_events"
  ADD CONSTRAINT "feedback_events_actor_user_id_fkey" FOREIGN KEY (actor_user_id) REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD CONSTRAINT "feedback_items_fix_stage_check"
    CHECK ((fix_stage = ANY (ARRAY['agent_working'::text, 'pr_open'::text, 'merged'::text, 'shipped'::text, 'verified'::text, 'reopened'::text])));

ALTER TABLE "feedbackkit"."access_tokens"
  ADD CONSTRAINT "access_tokens_feedback_id_fkey" FOREIGN KEY (feedback_id) REFERENCES feedbackkit.feedback_items(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."feedback_events"
  ADD CONSTRAINT "feedback_events_feedback_id_fkey" FOREIGN KEY (feedback_id) REFERENCES feedbackkit.feedback_items(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."feedback_watchers"
  ADD CONSTRAINT "feedback_watchers_feedback_id_fkey" FOREIGN KEY (feedback_id) REFERENCES feedbackkit.feedback_items(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."feedback_watchers"
  ADD CONSTRAINT "feedback_watchers_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."github_user_tokens"
  ADD CONSTRAINT "github_user_tokens_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."memberships"
  ADD CONSTRAINT "memberships_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."notification_preferences"
  ADD CONSTRAINT "notification_preferences_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."notifications"
  ADD CONSTRAINT "notifications_feedback_id_fkey" FOREIGN KEY (feedback_id) REFERENCES feedbackkit.feedback_items(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."notifications"
  ADD CONSTRAINT "notifications_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD CONSTRAINT "organization_billing_stripe_customer_id_key" UNIQUE (stripe_customer_id);

ALTER TABLE "feedbackkit"."organization_billing"
  ADD CONSTRAINT "organization_billing_stripe_subscription_id_key" UNIQUE (stripe_subscription_id);

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD CONSTRAINT "organization_invitations_accepted_by_fkey" FOREIGN KEY (accepted_by) REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD CONSTRAINT "organization_invitations_created_by_fkey" FOREIGN KEY (created_by) REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD CONSTRAINT "organization_invitations_token_key" UNIQUE (token);

ALTER TABLE "feedbackkit"."organizations"
  ADD CONSTRAINT "organizations_created_by_fkey" FOREIGN KEY (created_by) REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."analytics_events"
  ADD CONSTRAINT "analytics_events_organization_id_fkey" FOREIGN KEY (organization_id) REFERENCES feedbackkit.organizations(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."memberships"
  ADD CONSTRAINT "memberships_organization_id_fkey" FOREIGN KEY (organization_id) REFERENCES feedbackkit.organizations(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."notifications"
  ADD CONSTRAINT "notifications_organization_id_fkey" FOREIGN KEY (organization_id) REFERENCES feedbackkit.organizations(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD CONSTRAINT "organization_billing_organization_id_fkey" FOREIGN KEY (organization_id) REFERENCES feedbackkit.organizations(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."organization_invitations"
  ADD CONSTRAINT "organization_invitations_organization_id_fkey" FOREIGN KEY (organization_id) REFERENCES feedbackkit.organizations(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."projects"
  ADD CONSTRAINT "projects_organization_id_fkey" FOREIGN KEY (organization_id) REFERENCES feedbackkit.organizations(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."access_tokens"
  ADD CONSTRAINT "access_tokens_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."feedback_events"
  ADD CONSTRAINT "feedback_events_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."feedback_items"
  ADD CONSTRAINT "feedback_items_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."notifications"
  ADD CONSTRAINT "notifications_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."organization_billing"
  ADD CONSTRAINT "organization_billing_active_project_id_fkey" FOREIGN KEY (active_project_id) REFERENCES feedbackkit.projects(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."products"
  ADD CONSTRAINT "products_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."prompt_templates"
  ADD CONSTRAINT "prompt_templates_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."push_devices"
  ADD CONSTRAINT "push_devices_user_id_fkey" FOREIGN KEY (user_id) REFERENCES auth.users(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."releases"
  ADD CONSTRAINT "releases_created_by_fkey" FOREIGN KEY (created_by) REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."releases"
  ADD CONSTRAINT "releases_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."releases"
  ADD CONSTRAINT "releases_promoted_by_fkey" FOREIGN KEY (promoted_by) REFERENCES auth.users(id) ON DELETE SET NULL;

CREATE VIEW "feedbackkit"."release_readiness" WITH (security_invoker=true) AS  SELECT r.id AS release_id,
    r.project_id,
    r.build,
    r.version,
    r.commit_sha,
    r.product_key,
    r.channel,
    r.source,
    r.created_at,
    r.promoted_at,
    count(f.id) AS fixes,
    count(f.id) FILTER (WHERE (f.fix_stage = 'verified'::text)) AS verified,
    count(f.id) FILTER (WHERE (f.fix_stage = 'reopened'::text)) AS reopened,
    count(f.id) FILTER (WHERE ((f.fix_stage = 'shipped'::text) AND (f.reporter_id IS NOT NULL) AND (f.notify_reporter IS DISTINCT FROM false))) AS awaiting,
    count(f.id) FILTER (WHERE ((f.fix_stage = 'shipped'::text) AND ((f.reporter_id IS NULL) OR (f.notify_reporter = false)))) AS unreachable,
    r.pr_number
   FROM (feedbackkit.releases r
     LEFT JOIN feedbackkit.feedback_items f ON (((f.project_id = r.project_id) AND (f.fixed_in_build = r.build) AND ((r.product_key IS NULL) OR (f.product_keys = '{}'::text[]) OR (r.product_key = ANY (f.product_keys))))))
  GROUP BY r.id;

CREATE VIEW "feedbackkit"."release_tokens" WITH (security_invoker=true) AS  SELECT id,
    project_id,
    name,
    token_hash,
    token_prefix,
    created_by,
    created_at,
    last_used_at,
    revoked_at
   FROM feedbackkit.access_tokens
  WHERE (('releases:write'::text = ANY (scopes)) AND (parent_id IS NULL));

CREATE INDEX access_tokens_parent_idx ON feedbackkit.access_tokens USING btree (parent_id);

CREATE INDEX access_tokens_project_idx ON feedbackkit.access_tokens USING btree (project_id, created_at DESC);

CREATE INDEX analytics_events_created_idx ON feedbackkit.analytics_events USING btree (created_at DESC);

CREATE INDEX analytics_events_name_idx ON feedbackkit.analytics_events USING btree (name, created_at DESC);

CREATE INDEX cli_sessions_user_id_idx ON feedbackkit.cli_sessions USING btree (user_id);

CREATE INDEX feedback_events_feedback_idx ON feedbackkit.feedback_events USING btree (feedback_id, created_at);

CREATE INDEX feedback_events_project_idx ON feedbackkit.feedback_events USING btree (project_id, created_at DESC);

CREATE INDEX feedback_items_locked_idx ON feedbackkit.feedback_items USING btree (project_id)
  WHERE locked;

CREATE INDEX feedback_items_product_keys_idx ON feedbackkit.feedback_items USING gin (product_keys);

CREATE INDEX feedback_items_project_fix_stage_idx ON feedbackkit.feedback_items USING btree (project_id, fix_stage);

CREATE INDEX feedback_items_project_id_idx ON feedbackkit.feedback_items USING btree (project_id);

CREATE INDEX feedback_items_project_id_is_archived_idx ON feedbackkit.feedback_items USING btree (project_id, is_archived);

CREATE INDEX feedback_items_project_received_idx ON feedbackkit.feedback_items USING btree (project_id, received_at DESC);

CREATE INDEX feedback_items_project_reporter_idx ON feedbackkit.feedback_items USING btree (project_id, reporter_id)
  WHERE (reporter_id IS NOT NULL);

CREATE INDEX feedback_watchers_user_idx ON feedbackkit.feedback_watchers USING btree (user_id, created_at DESC);

CREATE INDEX memberships_user_id_idx ON feedbackkit.memberships USING btree (user_id);

CREATE INDEX notifications_user_idx ON feedbackkit.notifications USING btree (user_id, created_at DESC);

CREATE INDEX notifications_user_unread_idx ON feedbackkit.notifications USING btree (user_id)
  WHERE (read_at IS NULL);

CREATE INDEX organization_invitations_org_idx ON feedbackkit.organization_invitations USING btree (organization_id, created_at DESC);

CREATE INDEX products_project_id_idx ON feedbackkit.products USING btree (project_id);

CREATE INDEX push_devices_user_idx ON feedbackkit.push_devices USING btree (user_id);

CREATE INDEX releases_project_idx ON feedbackkit.releases USING btree (project_id, created_at DESC);

CREATE TRIGGER on_feedback_event_notify
  AFTER INSERT ON feedbackkit.feedback_events
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.notify_feedback_event();

CREATE TRIGGER feedback_items_resolved_at
  BEFORE INSERT OR UPDATE OF fix_stage, status ON feedbackkit.feedback_items
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.feedback_items_resolved_at();

CREATE TRIGGER feedback_items_token_guard
  BEFORE UPDATE ON feedbackkit.feedback_items
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.feedback_items_token_guard();

CREATE TRIGGER on_feedback_created_notify
  AFTER INSERT ON feedbackkit.feedback_items
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.notify_new_feedback();

CREATE TRIGGER enforce_member_limit
  BEFORE INSERT ON feedbackkit.memberships
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.enforce_member_limit();

CREATE TRIGGER on_membership_created_notify
  AFTER INSERT ON feedbackkit.memberships
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.notify_member_joined();

CREATE TRIGGER on_notification_created_push
  AFTER INSERT ON feedbackkit.notifications
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.dispatch_push_notification();

CREATE TRIGGER stamp_free_since
  BEFORE UPDATE OF plan, limits_exempt ON feedbackkit.organization_billing
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.stamp_free_since();

CREATE TRIGGER unlock_reports_on_upgrade
  AFTER UPDATE OF plan, limits_exempt, trial_ends_at ON feedbackkit.organization_billing
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.unlock_reports_on_upgrade();

CREATE TRIGGER enforce_invitation_limit
  BEFORE INSERT ON feedbackkit.organization_invitations
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.enforce_invitation_limit();

CREATE TRIGGER on_organization_created
  AFTER INSERT ON feedbackkit.organizations
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.create_default_billing();

CREATE TRIGGER enforce_project_limit
  BEFORE INSERT ON feedbackkit.projects
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.enforce_project_limit();

CREATE TRIGGER on_project_created
  AFTER INSERT ON feedbackkit.projects
  FOR EACH ROW
  EXECUTE FUNCTION feedbackkit.create_default_prompt_template();

CREATE POLICY "members can read access tokens in their orgs" ON "feedbackkit"."access_tokens"
  FOR SELECT
  TO "authenticated"
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "members can revoke access tokens in their orgs" ON "feedbackkit"."access_tokens"
  FOR UPDATE
  TO "authenticated"
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."access_tokens"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."access_tokens"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."access_tokens"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "members record their own events" ON "feedbackkit"."analytics_events"
  FOR INSERT
  TO "authenticated"
  WITH CHECK (((user_id = auth.uid()) AND ((organization_id IS NULL) OR (organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "visitors record page views" ON "feedbackkit"."analytics_events"
  FOR INSERT
  TO "anon"
  WITH CHECK (((user_id IS NULL) AND (organization_id IS NULL) AND (name = 'page_view'::text)));

CREATE POLICY "users can create their own cli sessions" ON "feedbackkit"."cli_sessions"
  FOR INSERT
  TO PUBLIC
  WITH CHECK ((user_id = auth.uid()));

CREATE POLICY "users can revoke their own cli sessions" ON "feedbackkit"."cli_sessions"
  FOR UPDATE
  TO PUBLIC
  USING ((user_id = auth.uid()))
  WITH CHECK ((user_id = auth.uid()));

CREATE POLICY "users can view their own cli sessions" ON "feedbackkit"."cli_sessions"
  FOR SELECT
  TO PUBLIC
  USING ((user_id = auth.uid()));

CREATE POLICY "members can add events in their orgs" ON "feedbackkit"."feedback_events"
  FOR INSERT
  TO PUBLIC
  WITH CHECK (((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))) AND (actor_type = ANY (ARRAY['user'::text, 'agent'::text])) AND
    (actor_user_id = auth.uid()) AND (EXISTS ( SELECT 1
   FROM feedbackkit.feedback_items f
  WHERE ((f.id = feedback_events.feedback_id) AND (f.project_id = feedback_events.project_id))))));

CREATE POLICY "members can read events in their orgs" ON "feedbackkit"."feedback_events"
  FOR SELECT
  TO PUBLIC
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."feedback_events"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."feedback_events"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."feedback_events"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "tokens can add agent events" ON "feedbackkit"."feedback_events"
  FOR INSERT
  TO "anon"
  WITH
    CHECK
    (((project_id = ( SELECT feedbackkit.token_project('feedback:write'::text) AS token_project)) AND ((( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids) IS NULL) OR
    (feedback_id = ANY (( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids)::uuid[]))) AND (actor_type = 'agent'::text) AND (actor_user_id IS NULL) AND
    (kind = ANY (ARRAY['comment'::text, 'question'::text, 'claimed'::text, 'pr_opened'::text, 'pr_merged'::text, 'status_changed'::text])) AND
    (((kind <> 'question'::text) AND (visible_to_reporter = false)) OR (project_id = ( SELECT feedbackkit.token_project('reporter:ask'::text) AS token_project))) AND
    (EXISTS ( SELECT 1
   FROM feedbackkit.feedback_items f
  WHERE ((f.id = feedback_events.feedback_id) AND (f.project_id = feedback_events.project_id))))));

CREATE POLICY "tokens can read timelines" ON "feedbackkit"."feedback_events"
  FOR SELECT
  TO "anon"
  USING
    (((project_id = ( SELECT feedbackkit.token_project('feedback:read'::text) AS token_project)) AND ((( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids) IS NULL) OR
    (feedback_id = ANY (( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids)::uuid[])))));

CREATE POLICY "locked reports are hidden" ON "feedbackkit"."feedback_items"
  AS RESTRICTIVE
  FOR SELECT
  TO PUBLIC
  USING ((NOT locked));

CREATE POLICY "members can manage feedback in their orgs" ON "feedbackkit"."feedback_items"
  FOR ALL
  TO PUBLIC
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."feedback_items"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."feedback_items"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."feedback_items"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "tokens can read reports" ON "feedbackkit"."feedback_items"
  FOR SELECT
  TO "anon"
  USING
    (((project_id = ( SELECT feedbackkit.token_project('feedback:read'::text) AS token_project)) AND ((( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids) IS NULL) OR
    (id = ANY (( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids)::uuid[])))));

CREATE POLICY "tokens can update reports" ON "feedbackkit"."feedback_items"
  FOR UPDATE
  TO "anon"
  USING
    (((project_id = ( SELECT feedbackkit.token_project('feedback:write'::text) AS token_project)) AND ((( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids) IS NULL) OR
    (id = ANY (( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids)::uuid[])))))
  WITH
    CHECK
    (((project_id = ( SELECT feedbackkit.token_project('feedback:write'::text) AS token_project)) AND ((( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids) IS NULL) OR
    (id = ANY (( SELECT feedbackkit.token_feedback_ids() AS token_feedback_ids)::uuid[])))));

CREATE POLICY "members manage their own watches" ON "feedbackkit"."feedback_watchers"
  FOR ALL
  TO PUBLIC
  USING (((user_id = auth.uid()) AND (EXISTS ( SELECT 1
   FROM feedbackkit.feedback_items f
  WHERE (f.id = feedback_watchers.feedback_id)))))
  WITH CHECK (((user_id = auth.uid()) AND (EXISTS ( SELECT 1
   FROM feedbackkit.feedback_items f
  WHERE (f.id = feedback_watchers.feedback_id)))));

CREATE POLICY "members can read memberships in their orgs" ON "feedbackkit"."memberships"
  FOR SELECT
  TO PUBLIC
  USING ((organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)));

CREATE POLICY "users can manage their notification preferences" ON "feedbackkit"."notification_preferences"
  FOR ALL
  TO PUBLIC
  USING ((user_id = auth.uid()))
  WITH CHECK ((user_id = auth.uid()));

CREATE POLICY "users can delete their notifications" ON "feedbackkit"."notifications"
  FOR DELETE
  TO PUBLIC
  USING ((user_id = auth.uid()));

CREATE POLICY "users can mark their notifications read" ON "feedbackkit"."notifications"
  FOR UPDATE
  TO PUBLIC
  USING ((user_id = auth.uid()))
  WITH CHECK ((user_id = auth.uid()));

CREATE POLICY "users can read their notifications" ON "feedbackkit"."notifications"
  FOR SELECT
  TO PUBLIC
  USING ((user_id = auth.uid()));

CREATE POLICY "members can read their org's billing" ON "feedbackkit"."organization_billing"
  FOR SELECT
  TO PUBLIC
  USING ((organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)));

CREATE POLICY "owners can read invitations" ON "feedbackkit"."organization_invitations"
  FOR SELECT
  TO PUBLIC
  USING ((organization_id IN ( SELECT feedbackkit.auth_owner_organization_ids() AS auth_owner_organization_ids)));

CREATE POLICY "members can read their orgs" ON "feedbackkit"."organizations"
  FOR SELECT
  TO PUBLIC
  USING ((id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)));

CREATE POLICY "owners can rename their orgs" ON "feedbackkit"."organizations"
  FOR UPDATE
  TO PUBLIC
  USING ((id IN ( SELECT feedbackkit.auth_owner_organization_ids() AS auth_owner_organization_ids)))
  WITH CHECK ((id IN ( SELECT feedbackkit.auth_owner_organization_ids() AS auth_owner_organization_ids)));

CREATE POLICY "members can manage products in their orgs" ON "feedbackkit"."products"
  FOR ALL
  TO PUBLIC
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."products"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."products"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."products"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "tokens can read products" ON "feedbackkit"."products"
  FOR SELECT
  TO "anon"
  USING ((project_id = ( SELECT feedbackkit.token_project('feedback:read'::text) AS token_project)));

CREATE POLICY "members can manage projects in their orgs" ON "feedbackkit"."projects"
  FOR ALL
  TO PUBLIC
  USING ((organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))
  WITH CHECK ((organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."projects"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write(organization_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."projects"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write(organization_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."projects"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write(organization_id));

CREATE POLICY "tokens can read their project" ON "feedbackkit"."projects"
  FOR SELECT
  TO "anon"
  USING ((id = ( SELECT feedbackkit.token_project(NULL::text) AS token_project)));

CREATE POLICY "members can manage prompt templates in their orgs" ON "feedbackkit"."prompt_templates"
  FOR ALL
  TO PUBLIC
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."prompt_templates"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."prompt_templates"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."prompt_templates"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "tokens can read prompt templates" ON "feedbackkit"."prompt_templates"
  FOR SELECT
  TO "anon"
  USING ((project_id = ( SELECT feedbackkit.token_project('feedback:read'::text) AS token_project)));

CREATE POLICY "users can remove their push devices" ON "feedbackkit"."push_devices"
  FOR DELETE
  TO PUBLIC
  USING ((user_id = auth.uid()));

CREATE POLICY "users can see their push devices" ON "feedbackkit"."push_devices"
  FOR SELECT
  TO PUBLIC
  USING ((user_id = auth.uid()));

CREATE POLICY "members can manage releases in their orgs" ON "feedbackkit"."releases"
  FOR ALL
  TO PUBLIC
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."releases"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."releases"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."releases"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "tokens can read releases" ON "feedbackkit"."releases"
  FOR SELECT
  TO "anon"
  USING ((project_id = ( SELECT feedbackkit.token_project('feedback:read'::text) AS token_project)));

ALTER PUBLICATION "supabase_realtime" ADD TABLE "feedbackkit"."notifications";

REVOKE ALL ON FUNCTION "feedbackkit"."accept_invitation"(text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."accept_invitation"(text) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."access_token_info"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."access_token_info"() TO "anon", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."analytics_funnel"(timestamp WITH time zone) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."analytics_funnel"(timestamp WITH time zone) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."create_access_token"(uuid, text, text[], timestamp WITH time zone) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."create_access_token"(uuid, text, text[], timestamp WITH time zone) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."create_invitation"(uuid, text, feedbackkit.membership_role) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."create_invitation"(uuid, text, feedbackkit.membership_role) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."create_organization"(text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."create_organization"(text) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."create_release_token"(uuid, text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."create_release_token"(uuid, text) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."delete_my_account"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."delete_my_account"() TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."delete_organization"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."delete_organization"(uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."disconnect_github_user"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."disconnect_github_user"() TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."ensure_default_organization"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."ensure_default_organization"() TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."free_media_to_expire"(integer) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."free_media_to_expire"(integer) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."get_invitation"(text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."get_invitation"(text) TO "anon", "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."github_user_connection"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."github_user_connection"() TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."is_org_owner"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."is_org_owner"(uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."issue_access_token"(uuid, integer, text, uuid[]) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."issue_access_token"(uuid, integer, text, uuid[]) TO "anon", "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."member_can_write"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."member_can_write"(uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."my_sole_organization_storage_paths"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."my_sole_organization_storage_paths"() TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."new_token_plaintext"(text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."new_token_plaintext"(text) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."notify_org_members"(uuid, uuid, uuid, text, text, text, uuid, boolean, jsonb) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."notify_org_members"(uuid, uuid, uuid, text, text, text, uuid, boolean, jsonb) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."notify_watchers"(feedbackkit.feedback_events) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."notify_watchers"(feedbackkit.feedback_events) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."organization_members"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."organization_members"(uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."organization_usage"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."organization_usage"(uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."previews_to_expire"(integer) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."previews_to_expire"(integer) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."project_accepts_report"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."project_accepts_report"(uuid) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."record_release_system"(uuid, text, text, text, text, text, uuid[], text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."record_release_system"(uuid, text, text, text, text, text, uuid[], text) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."register_push_device"(text, text, text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."register_push_device"(text, text, text) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."remove_member"(uuid, uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."remove_member"(uuid, uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."report_admission"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."report_admission"(uuid) TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."request_access_token"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."request_access_token"() TO "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."revoke_invitation"(uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."revoke_invitation"(uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."set_active_project"(uuid, uuid) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."set_active_project"(uuid, uuid) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."token_feedback"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."token_feedback"() TO "anon", "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."token_feedback_ids"() FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."token_feedback_ids"() TO "anon", "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."token_project"(text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."token_project"(text) TO "anon", "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."unregister_push_device"(text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."unregister_push_device"(text) TO "authenticated", "service_role";

REVOKE ALL ON FUNCTION "feedbackkit"."update_member_role"(uuid, uuid, feedbackkit.membership_role) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."update_member_role"(uuid, uuid, feedbackkit.membership_role) TO "authenticated", "service_role";

GRANT USAGE ON SCHEMA "feedbackkit" TO "anon", "authenticated", "service_role";

GRANT SELECT, USAGE ON SEQUENCE "feedbackkit"."analytics_events_id_seq" TO "anon", "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."access_tokens" TO "authenticated", "service_role";

GRANT INSERT ON TABLE "feedbackkit"."analytics_events" TO "anon";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."analytics_events" TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."cli_sessions" TO "authenticated", "service_role";

GRANT INSERT, SELECT ON TABLE "feedbackkit"."feedback_events" TO "anon";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."feedback_events" TO "authenticated", "service_role";

GRANT SELECT, UPDATE ON TABLE "feedbackkit"."feedback_items" TO "anon";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."feedback_items" TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."feedback_watchers" TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."github_user_tokens" TO "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."memberships" TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."notification_preferences" TO "authenticated", "service_role";

GRANT UPDATE ("read_at") ON TABLE "feedbackkit"."notifications" TO "authenticated";

GRANT DELETE, SELECT ON TABLE "feedbackkit"."notifications" TO "authenticated";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."notifications" TO "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."organization_billing" TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."organization_invitations" TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."organizations" TO "authenticated", "service_role";

GRANT SELECT ON TABLE "feedbackkit"."products" TO "anon";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."products" TO "authenticated", "service_role";

GRANT SELECT ON TABLE "feedbackkit"."projects" TO "anon";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."projects" TO "authenticated", "service_role";

GRANT SELECT ON TABLE "feedbackkit"."prompt_templates" TO "anon";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."prompt_templates" TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."push_devices" TO "authenticated", "service_role";

GRANT SELECT ON TABLE "feedbackkit"."releases" TO "anon";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."releases" TO "authenticated", "service_role";

GRANT SELECT ON TABLE "feedbackkit"."release_readiness" TO "anon", "authenticated", "service_role";

GRANT SELECT ON TABLE "feedbackkit"."release_tokens" TO "authenticated", "service_role";

INSERT INTO storage.buckets (id, name, public)
VALUES ('feedbackkit', 'feedbackkit', false)
ON CONFLICT (id) DO NOTHING;

CREATE POLICY "feedbackkit: members can read their org's screenshots"
  ON storage.objects FOR SELECT
  USING (
    bucket_id = 'feedbackkit'
    AND feedbackkit.try_cast_uuid((storage.foldername(name))[1]) IN (
      SELECT id FROM feedbackkit.projects WHERE organization_id IN (SELECT feedbackkit.auth_organization_ids())
    )
  );

CREATE POLICY "feedbackkit: members can upload to their org's screenshots"
  ON storage.objects FOR INSERT
  WITH CHECK (
    bucket_id = 'feedbackkit'
    AND feedbackkit.try_cast_uuid((storage.foldername(name))[1]) IN (
      SELECT id FROM feedbackkit.projects WHERE organization_id IN (SELECT feedbackkit.auth_organization_ids())
    )
  );

CREATE POLICY "feedbackkit: members can delete their org's screenshots"
  ON storage.objects FOR DELETE
  USING (
    bucket_id = 'feedbackkit'
    AND feedbackkit.try_cast_uuid((storage.foldername(name))[1]) IN (
      SELECT id FROM feedbackkit.projects WHERE organization_id IN (SELECT feedbackkit.auth_organization_ids())
    )
  );

CREATE POLICY "feedbackkit: tokens can read their project's screenshots"
  ON storage.objects FOR SELECT TO anon
  USING (
    bucket_id = 'feedbackkit'
    AND feedbackkit.try_cast_uuid((storage.foldername(name))[1]) = (SELECT feedbackkit.token_project('feedback:read'))
    AND (
      (SELECT feedbackkit.token_feedback_ids()) IS NULL
      OR feedbackkit.try_cast_uuid((storage.foldername(name))[2]) = ANY((SELECT feedbackkit.token_feedback_ids())::uuid[])
    )
  );
