# Self-hosting

A Flightplan server is one small Node process with one SQLite file. Each server is one **space**
in the app: run one for yourself, and your company can run its own.

## Run it

With Docker:

```sh
git clone https://github.com/tianhaoz95/hejitech-apps && cd hejitech-apps/projects/flightplan/services/server
docker compose up -d
docker compose exec flightplan node src/main.ts pair
```

Or with Node 22.18 or newer (no `npm install` needed; the server has no dependencies):

```sh
FLIGHTPLAN_HOST=0.0.0.0 node src/main.ts serve
```

On first start it creates your user and prints a **pairing code**. In the app, go to Spaces → Add
space and enter the server address and the code. Codes work once and expire after 15 minutes
(`pair --ttl 120` for longer).

## Settings

| Variable | Default | What |
|---|---|---|
| `FLIGHTPLAN_DB` | `./data/flightplan.db` | The SQLite file (back it up; it is everything) |
| `FLIGHTPLAN_HOST` / `FLIGHTPLAN_PORT` | `127.0.0.1` / `8790` | Where it listens |
| `FLIGHTPLAN_PUBLIC_URL` | the request's origin | The address phones and agents use (shown in setup snippets) |
| `FLIGHTPLAN_SPACE_NAME` | `Personal` | What the app calls this space |
| `FLIGHTPLAN_DISPLAY_POLICY` | `side_by_side` | `busy` shows it only as busy time next to other spaces; `separate` keeps it out of "All" |

## Reaching it from your phone

On your home network, `http://<computer-ip>:8790` works (allow **Local Network** when the app
asks). Anywhere else, use HTTPS: [Tailscale Serve](https://tailscale.com/kb/1312/serve), Caddy or a
Cloudflare Tunnel in front of port 8790.

## Several people

A company server can hold one user per person: `node src/main.ts user add "Ada"`, then
`node src/main.ts pair ada`. Each user's calendar, agents and landings are separate.
