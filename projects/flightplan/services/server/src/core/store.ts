// The storage port. Everything above it (service, MCP, HTTP) is runtime-agnostic; a backend only
// implements this interface: SQLite on Node today (src/node/sqlite-store.ts), D1 on Cloudflare
// Workers or Postgres on Supabase later. Records are JSON documents keyed by (user, kind, id) with
// three indexed columns, which every one of those databases does well.

export type Kind =
  | "user" | "token" | "pairing" // global (user = "")
  | "settings" | "meta" | "agent" | "entry" | "block" | "plan" | "task" | "run" | "landing" | "routine";

export interface Index {
  /** Start instant (ms) for time-ranged records. */
  t0?: number | null;
  /** End instant (ms). */
  t1?: number | null;
  status?: string | null;
}

export interface Query {
  /** Records overlapping [from, to): t0 < to and t1 > from. */
  from?: number;
  to?: number;
  status?: string[];
}

export interface Store {
  get<T>(user: string, kind: Kind, id: string): Promise<T | undefined>;
  put<T extends { id: string }>(user: string, kind: Kind, value: T, index?: Index): Promise<void>;
  delete(user: string, kind: Kind, id: string): Promise<void>;
  list<T>(user: string, kind: Kind, q?: Query): Promise<T[]>;
  /** Runs `fn` atomically and serialized with every other transaction. */
  transaction<R>(fn: () => Promise<R>): Promise<R>;
  close?(): void;
}

/** In-memory store for tests and the Workers port's unit tests. */
export class MemoryStore implements Store {
  private rows = new Map<string, { value: unknown; index: Index }>();
  private chain: Promise<unknown> = Promise.resolve();
  private k(user: string, kind: Kind, id: string) { return `${user}\u0000${kind}\u0000${id}`; }

  async get<T>(user: string, kind: Kind, id: string) {
    const r = this.rows.get(this.k(user, kind, id));
    return r ? structuredClone(r.value) as T : undefined;
  }
  async put<T extends { id: string }>(user: string, kind: Kind, value: T, index: Index = {}) {
    this.rows.set(this.k(user, kind, value.id), { value: structuredClone(value), index });
  }
  async delete(user: string, kind: Kind, id: string) { this.rows.delete(this.k(user, kind, id)); }
  async list<T>(user: string, kind: Kind, q: Query = {}) {
    const prefix = `${user}\u0000${kind}\u0000`;
    const out: T[] = [];
    for (const [key, r] of this.rows) {
      if (!key.startsWith(prefix)) continue;
      if (q.status && !q.status.includes(r.index.status ?? "")) continue;
      if (q.to != null && (r.index.t0 == null || r.index.t0 >= q.to)) continue;
      if (q.from != null && (r.index.t1 == null || r.index.t1 <= q.from)) continue;
      out.push(structuredClone(r.value) as T);
    }
    return out;
  }
  transaction<R>(fn: () => Promise<R>): Promise<R> {
    const next = this.chain.then(fn, fn);
    this.chain = next.catch(() => undefined);
    return next;
  }
}
