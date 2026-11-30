// Serves the fetch-style handler on Node's http module (no framework).
import { createServer, type IncomingMessage, type ServerResponse } from "node:http";
import { handle } from "../core/http.ts";
import type { Flightplan } from "../core/service.ts";

async function toRequest(req: IncomingMessage, origin: string): Promise<Request> {
  const chunks: Buffer[] = [];
  let size = 0;
  for await (const c of req) {
    size += (c as Buffer).length;
    if (size > 2_000_000) throw new Error("body too large");
    chunks.push(c as Buffer);
  }
  const headers = new Headers();
  for (const [k, v] of Object.entries(req.headers)) if (typeof v === "string") headers.set(k, v); else if (Array.isArray(v)) headers.set(k, v.join(", "));
  const method = req.method ?? "GET";
  return new Request(new URL(req.url ?? "/", origin), { method, headers, body: method === "GET" || method === "HEAD" ? undefined : Buffer.concat(chunks) });
}

async function send(res: ServerResponse, r: Response) {
  res.statusCode = r.status;
  r.headers.forEach((v, k) => res.setHeader(k, v));
  res.end(r.body ? Buffer.from(await r.arrayBuffer()) : undefined);
}

export function serve(fp: Flightplan, opts: { host: string; port: number; log?: boolean }) {
  const server = createServer(async (req, res) => {
    const t = Date.now();
    try {
      const r = await handle(fp, await toRequest(req, `http://${req.headers.host ?? "localhost"}`));
      await send(res, r);
      if (opts.log) console.log(`${req.method} ${req.url?.split("?")[0]} ${r.status} ${Date.now() - t}ms`);
    } catch (e) {
      console.error(e);
      res.statusCode = 400;
      res.end();
    }
  });
  return new Promise<typeof server>((resolve) => server.listen(opts.port, opts.host, () => resolve(server)));
}
