SET local check_function_bodies = off;

CREATE TABLE "feedbackkit"."session_improvements" (
  "id"            uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "project_id"    uuid                     NOT NULL,
  "title"         text                     NOT NULL,
  "detail"        text                     NOT NULL DEFAULT ''::text,
  "category"      text                     NOT NULL DEFAULT 'friction'::text,
  "impact"        text                     NOT NULL DEFAULT 'medium'::text,
  "evidence"      jsonb                    NOT NULL DEFAULT '[]'::jsonb,
  "status"        text                     NOT NULL DEFAULT 'proposed'::text,
  "proposed_by"   text,
  "decision_note" text,
  "result"        text,
  "created_at"    timestamp with time zone NOT NULL DEFAULT now(),
  "decided_at"    timestamp with time zone,
  "done_at"       timestamp with time zone,
  CONSTRAINT "session_improvements_category_check" CHECK ((category = ANY (ARRAY['friction'::text, 'layout'::text, 'speed'::text, 'wording'::text, 'missing'::text, 'bug'::text]))),
  CONSTRAINT "session_improvements_detail_check" CHECK ((char_length(detail) <= 8000)),
  CONSTRAINT "session_improvements_impact_check" CHECK ((impact = ANY (ARRAY['high'::text, 'medium'::text, 'low'::text]))),
  CONSTRAINT "session_improvements_pkey" PRIMARY KEY (id),
  CONSTRAINT "session_improvements_status_check" CHECK ((status = ANY (ARRAY['proposed'::text, 'accepted'::text, 'rejected'::text, 'done'::text]))),
  CONSTRAINT "session_improvements_title_check" CHECK (((char_length(title) >= 1) AND (char_length(title) <= 200)))
);

ALTER TABLE "feedbackkit"."session_improvements"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."test_sessions" (
  "id"          uuid                     NOT NULL,
  "project_id"  uuid                     NOT NULL,
  "tester_id"   uuid,
  "mode"        text                     NOT NULL,
  "started_at"  timestamp with time zone NOT NULL,
  "duration_ms" integer                  NOT NULL,
  "environment" jsonb                    NOT NULL DEFAULT '{}'::jsonb,
  "events"      jsonb                    NOT NULL DEFAULT '[]'::jsonb,
  "event_count" integer                  NOT NULL DEFAULT 0,
  "summary"     jsonb                    NOT NULL DEFAULT '{}'::jsonb,
  "note"        text,
  "video_path"  text,
  "video_bytes" bigint,
  "video_state" text                     NOT NULL DEFAULT 'none'::text,
  "received_at" timestamp with time zone NOT NULL DEFAULT now(),
  "reviewed_at" timestamp with time zone,
  CONSTRAINT "test_sessions_duration_ms_check" CHECK ((duration_ms >= 0)),
  CONSTRAINT "test_sessions_mode_check" CHECK ((mode = ANY (ARRAY['trace'::text, 'video'::text]))),
  CONSTRAINT "test_sessions_pkey" PRIMARY KEY (id),
  CONSTRAINT "test_sessions_video_state_check" CHECK ((video_state = ANY (ARRAY['none'::text, 'pending'::text, 'ready'::text, 'expired'::text])))
);

ALTER TABLE "feedbackkit"."test_sessions"
  ENABLE ROW LEVEL SECURITY;

CREATE TABLE "feedbackkit"."testers" (
  "id"           uuid                     NOT NULL DEFAULT gen_random_uuid(),
  "project_id"   uuid                     NOT NULL,
  "name"         text                     NOT NULL,
  "code_hash"    text                     NOT NULL,
  "created_by"   uuid,
  "created_at"   timestamp with time zone NOT NULL DEFAULT now(),
  "last_seen_at" timestamp with time zone,
  "revoked_at"   timestamp with time zone,
  CONSTRAINT "testers_code_hash_key" UNIQUE (code_hash),
  CONSTRAINT "testers_name_check" CHECK (((char_length(name) >= 1) AND (char_length(name) <= 80))),
  CONSTRAINT "testers_pkey" PRIMARY KEY (id)
);

ALTER TABLE "feedbackkit"."testers"
  ENABLE ROW LEVEL SECURITY;

CREATE OR REPLACE FUNCTION feedbackkit.create_tester (
  p_project_id uuid,
  p_name       text
)
  RETURNS text
  LANGUAGE plpgsql
  SECURITY DEFINER
  SET search_path TO 'feedbackkit'
  AS $function$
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
$function$;

ALTER TABLE "feedbackkit"."session_improvements"
  ADD CONSTRAINT "session_improvements_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."test_sessions"
  ADD CONSTRAINT "test_sessions_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

ALTER TABLE "feedbackkit"."testers"
  ADD CONSTRAINT "testers_created_by_fkey" FOREIGN KEY (created_by) REFERENCES auth.users(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."test_sessions"
  ADD CONSTRAINT "test_sessions_tester_id_fkey" FOREIGN KEY (tester_id) REFERENCES feedbackkit.testers(id) ON DELETE SET NULL;

ALTER TABLE "feedbackkit"."testers"
  ADD CONSTRAINT "testers_project_id_fkey" FOREIGN KEY (project_id) REFERENCES feedbackkit.projects(id) ON DELETE CASCADE;

CREATE INDEX session_improvements_project_idx ON feedbackkit.session_improvements USING btree (project_id, status, created_at DESC);

CREATE INDEX test_sessions_project_idx ON feedbackkit.test_sessions USING btree (project_id, started_at DESC);

CREATE INDEX test_sessions_received_idx ON feedbackkit.test_sessions USING btree (received_at);

CREATE INDEX test_sessions_tester_idx ON feedbackkit.test_sessions USING btree (tester_id);

CREATE INDEX testers_project_idx ON feedbackkit.testers USING btree (project_id, created_at DESC);

CREATE POLICY "members can manage improvements in their orgs" ON "feedbackkit"."session_improvements"
  FOR ALL
  TO "authenticated"
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't delete" ON "feedbackkit"."session_improvements"
  AS RESTRICTIVE
  FOR DELETE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't insert" ON "feedbackkit"."session_improvements"
  AS RESTRICTIVE
  FOR INSERT
  TO "authenticated"
  WITH CHECK (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."session_improvements"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "members can mark sessions reviewed in their orgs" ON "feedbackkit"."test_sessions"
  FOR UPDATE
  TO "authenticated"
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "members can read sessions in their orgs" ON "feedbackkit"."test_sessions"
  FOR SELECT
  TO "authenticated"
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."test_sessions"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

CREATE POLICY "members can read testers in their orgs" ON "feedbackkit"."testers"
  FOR SELECT
  TO "authenticated"
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "members can revoke testers in their orgs" ON "feedbackkit"."testers"
  FOR UPDATE
  TO "authenticated"
  USING ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))))
  WITH CHECK ((project_id IN ( SELECT projects.id
   FROM feedbackkit.projects
  WHERE (projects.organization_id IN ( SELECT feedbackkit.auth_organization_ids() AS auth_organization_ids)))));

CREATE POLICY "read-only members can't update" ON "feedbackkit"."testers"
  AS RESTRICTIVE
  FOR UPDATE
  TO "authenticated"
  USING (feedbackkit.member_can_write_project(project_id));

REVOKE ALL ON FUNCTION "feedbackkit"."create_tester"(uuid, text) FROM PUBLIC;

GRANT EXECUTE ON FUNCTION "feedbackkit"."create_tester"(uuid, text) TO "authenticated", "service_role";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."session_improvements" TO "authenticated", "service_role";

GRANT UPDATE ("reviewed_at") ON TABLE "feedbackkit"."test_sessions" TO "authenticated";

GRANT SELECT ON TABLE "feedbackkit"."test_sessions" TO "authenticated";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."test_sessions" TO "service_role";

GRANT SELECT ("created_at") ON TABLE "feedbackkit"."testers" TO "authenticated";

GRANT SELECT ("created_by") ON TABLE "feedbackkit"."testers" TO "authenticated";

GRANT SELECT ("id") ON TABLE "feedbackkit"."testers" TO "authenticated";

GRANT SELECT ("last_seen_at") ON TABLE "feedbackkit"."testers" TO "authenticated";

GRANT SELECT ("name"), UPDATE ("name") ON TABLE "feedbackkit"."testers" TO "authenticated";

GRANT SELECT ("project_id") ON TABLE "feedbackkit"."testers" TO "authenticated";

GRANT SELECT ("revoked_at"), UPDATE ("revoked_at") ON TABLE "feedbackkit"."testers" TO "authenticated";

GRANT DELETE, INSERT, SELECT, UPDATE ON TABLE "feedbackkit"."testers" TO "service_role";
