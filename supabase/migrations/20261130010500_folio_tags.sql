alter table "folio"."artifacts" add column "tags" text[] not null default '{}'::text[];

create index "artifacts_tags" on "folio"."artifacts" using gin ("tags");
