// SQLite store for self-hosting (node:sqlite, built into Node 22.13+; no native modules to build).
import { DatabaseSync } from "node:sqlite";
import { mkdirSync } from "node:fs";
import { dirname } from "node:path";
import type { Index, Kind, Query, Store } from "../core/store.ts";

export class SqliteStore implements Store {
  private db: DatabaseSync;
  private chain: Promise<unknown> = Promise.resolve();
  private depth = 0;

  constructor(path: string) {
    if (path !== ":memory:") mkdirSync(dirname(path), { recursive: true });
    this.db = new DatabaseSync(path);
    this.db.exec(`
      pragma journal_mode = wal;
      pragma busy_timeout = 5000;
      create table if not exists records (
        user text not null,
        kind text not null,
        id text not null,
        t0 integer,
        t1 integer,
        status text,
        data text not null,
        updated_at integer not null,
        primary key (user, kind, id)
      );
      create index if not exists records_time on records (user, kind, t0, t1);
      create index if not exists records_status on records (user, kind, status);
    `);
  }

  async get<T>(user: string, kind: Kind, id: string) {
    const r = this.db.prepare("select data from records where user = ? and kind = ? and id = ?").get(user, kind, id) as { data: string } | undefined;
    return r ? JSON.parse(r.data) as T : undefined;
  }

  async put<T extends { id: string }>(user: string, kind: Kind, value: T, index: Index = {}) {
    this.db.prepare(`insert into records (user, kind, id, t0, t1, status, data, updated_at) values (?, ?, ?, ?, ?, ?, ?, ?)
      on conflict (user, kind, id) do update set t0 = excluded.t0, t1 = excluded.t1, status = excluded.status, data = excluded.data, updated_at = excluded.updated_at`)
      .run(user, kind, value.id, index.t0 ?? null, index.t1 ?? null, index.status ?? null, JSON.stringify(value), Date.now());
  }

  async delete(user: string, kind: Kind, id: string) {
    this.db.prepare("delete from records where user = ? and kind = ? and id = ?").run(user, kind, id);
  }

  async list<T>(user: string, kind: Kind, q: Query = {}) {
    let sql = "select data from records where user = ? and kind = ?";
    const args: Array<string | number> = [user, kind];
    if (q.to != null) { sql += " and t0 < ?"; args.push(q.to); }
    if (q.from != null) { sql += " and t1 > ?"; args.push(q.from); }
    if (q.status?.length) { sql += ` and status in (${q.status.map(() => "?").join(",")})`; args.push(...q.status); }
    sql += " order by t0, id";
    return (this.db.prepare(sql).all(...args) as Array<{ data: string }>).map((r) => JSON.parse(r.data) as T);
  }

  transaction<R>(fn: () => Promise<R>): Promise<R> {
    const run = async () => {
      this.db.exec("begin immediate");
      try {
        const r = await fn();
        this.db.exec("commit");
        return r;
      } catch (e) {
        this.db.exec("rollback");
        throw e;
      }
    };
    const next = this.chain.then(run, run);
    this.chain = next.catch(() => undefined);
    return next;
  }

  close() { this.db.close(); }
}
