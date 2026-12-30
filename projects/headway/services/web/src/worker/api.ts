// The API (/api/*) for the web page, the iPhone app and the glasses plugin.
//
// Who may call what:
//   none                          stations, any board, a train's progress, status; POST /api/pair (throttled)
//   widget key (?key=)            GET /api/widget, the Even Hub Dashboard Widget (widget.ts)
//   session or glasses token      the user's commute board, the tracked train, the train they're on
//   Supabase session (web, iPhone) settings, pairing codes, devices, push registration, agent tokens, family group, delete data
//   session                        GET /api/pro, POST /api/appstore/transactions, /api/play/purchases, /api/billing/checkout|portal
// Without Pro, the web pages and the glasses get 402 pro_required for everything signed in (billing.ts).
import { devClock, now as clockNow } from "./clock.ts";
import { appleKey, revokeIfPossible } from "./apple.ts";
import { board, boardWeather, checkSettings, defaultServiceDay, weatherReport, WEATHER_CELLS, isTravelMode, clock, commuteArrival, commuteBoard, commuteDoneCard, detectOnTrain, newLeg, onTrainCard, stillOnTrain, normalizeSettings, progress, staticSchedule, station, STATIONS, timetableDaysLeft, TIMETABLE, tripProgressStops, validOrigin, type CommuteDone, type ExpressPreference, type OnTrainSample, type ServiceDay, type TravelMode, type Notification, type Settings, type Tracked } from "@headway/core";
import { apnsConfigured, fcmConfigured, NOT_BOARD_ACTIVITY, PUSH_DEVICE_COLUMNS, pushConfigured, sendPush } from "./push.ts";
import { reviewSignIn } from "./review.ts";
import { handleFamily, leaveFamily } from "./family.ts";
import { loadWeather } from "./weather.ts";
import { agentCanEdit, recentAgentChanges, setAgentCanEdit, undoAgentChange } from "./agent.ts";
import {
  admin, bearer, createEtaShare, json, loadCommuteDone, loadEtaShare, loadLastRide, loadOnTrain, loadSettings, loadSnapshot, loadTracked, pairingCode, PAIRING_CODE_TTL_MS, PREFIX, randomToken, resolveDevice,
  revokeEtaShares, saveCommuteDone, saveLastRide, saveOnTrain, type OnTrainSession, saveSettings, saveTracked, sha256, supabaseUser, updateEtaShareExpiry, type Db, type Env,
} from "./store.ts";
import { AdminError, getAdminOverview, getAdminUserDetail, getAdminUsers, isAdmin, requireAdmin } from "./admin.ts";
import { checkout, fromBrowser, offers, portal, proRequired, proStatus, StripeError } from "./billing.ts";
import { recordTransactions } from "./appstore.ts";
import { freshProStatus, PlayError, recordPlayPurchases } from "./play.ts";
import { widget } from "./widget.ts";

/** What a signed-in account can still do without Pro on the web: delete its data. */
const OPEN_WITHOUT_PRO = new Set(["/api/account"]);

/** Every table holding a user's Headway rows (DELETE /api/account, the review account's reset). */
/** An FCM registration token: URL-safe base64 with a colon, around 150–250 characters (never plain hex, which is an APNs token). */
const FCM_TOKEN = /^(?=.*[^0-9a-fA-F])[A-Za-z0-9_:\-]{64,4096}$/;
const USER_TABLES = ["profiles", "pairing_codes", "device_tokens", "access_tokens", "push_devices", "activity_tokens", "tracked_trips", "sent_notifications", "agent_access", "agent_changes"] as const;

/** "Not on this train" holds this long, so the same stretch of track doesn't ask again. */
const DISMISS_ON_TRAIN_MS = 20 * 60_000;
const PAIR_FAILURES_PER_WINDOW = 10;
const PAIR_WINDOW_SEC = 600;

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, content-type",
  "Access-Control-Allow-Methods": "GET, POST, PUT, DELETE, OPTIONS",
};
const reply = (body: unknown, status = 200, extra: Record<string, string> = {}) => json(body, status, { ...cors, ...extra });

type Ride = { trip_id: string; to?: string } | null | undefined;

/**
 * The leg the rider finished today. With a location (`here`, used for this and dropped), a ride that
 * ends at a leg's destination marks it; turning its alerts back on for the day (`resumed`) sticks.
 */
async function commuteDone(env: Env, userId: string, settings: Settings, rides: () => Ride[] | Promise<Ride[]>, here: { lat: number; lon: number; speed?: number } | null, now: number): Promise<CommuteDone | null> {
  if (settings.alerts.stop_when_done === false || !(settings.morning || settings.evening)) return null;
  const existing = await loadCommuteDone(env, userId);
  if (!here) return existing;
  for (const ride of await rides()) {
    const arrived = ride?.trip_id ? commuteArrival(settings, ride, here, now) : null;
    if (!arrived) continue;
    if (existing && existing.date === arrived.date && existing.part === arrived.part) return existing;
    await saveCommuteDone(env, userId, arrived);
    return arrived;
  }
  return existing;
}

type Caller = { userId: string; via: "session" | "device"; email?: string; name?: string };

async function caller(env: Env, db: Db, req: Request): Promise<Caller | null> {
  const token = bearer(req);
  if (token.startsWith(PREFIX.device)) {
    const d = await resolveDevice(db, token);
    return d ? { userId: d.userId, via: "device" } : null;
  }
  const u = await supabaseUser(env, req);
  return u ? { userId: u.id, via: "session", email: u.email, name: u.name } : null;
}

const pairOf = (url: URL) => {
  const from = url.searchParams.get("from"), to = url.searchParams.get("to");
  return from && to ? { from, to } : undefined;
};

function checkTracked(body: Partial<Tracked> | null): Tracked | string {
  if (!body) return "send { trip_id, service_date, from, to }";
  const trip = TIMETABLE.trips.find((t) => t.id === body.trip_id);
  if (!trip) return "unknown train";
  if (!/^\d{8}$/.test(String(body.service_date ?? ""))) return "service_date must be YYYYMMDD";
  if (!station(String(body.from ?? "")) || !station(String(body.to ?? ""))) return "unknown station";
  return { trip_id: trip.id, service_date: String(body.service_date), from: String(body.from), to: String(body.to) };
}

export async function handleApi(req: Request, env: Env, url: URL): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { headers: cors });
  const db = admin(env);
  const path = url.pathname;
  if (path === "/api/dev/clock") return devClock(req, env);
  const now = clockNow(env);

  const expressParam = (url.searchParams.get("express") ?? url.searchParams.get("express_preference")) as ExpressPreference | null;
  const validExpress = expressParam === "all" || expressParam === "prefer_express" || expressParam === "express_only" ? expressParam : undefined;
  // The rider's location (`lat`, `lon`) for a rough travel estimate to the departure station: used
  // for this one board, never stored or logged. `mode` (walk | drive | bike | ebike | scooter) overrides the leg's.
  const origin = validOrigin(url.searchParams.get("lat"), url.searchParams.get("lon"));
  const modeParam = url.searchParams.get("mode");
  const travelMode: TravelMode | undefined = isTravelMode(modeParam) ? modeParam : undefined;
  const travelOpts = origin ? { origin, ...(travelMode ? { travelMode } : {}) } : {};

  // ------------------------------------------------------------ public
  if (path === "/api/stations" && req.method === "GET") {
    return reply(STATIONS.map(({ id, name, short, lat, lon }) => ({ id, name, short, lat, lon })), 200, { "Cache-Control": "public, max-age=86400" });
  }
  if (path === "/api/board" && req.method === "GET") {
    const p = pairOf(url);
    if (!p) return reply({ error: "send ?from=<station>&to=<station> (ids from /api/stations)" }, 400);
    const b = board(p.from, p.to, now, await loadSnapshot(db), "custom", TIMETABLE, { ...(validExpress ? { expressPreference: validExpress } : {}), ...travelOpts });
    if (b) b.weather = boardWeather(await loadWeather(env), b, now);
    return b ? reply(b, 200, { "Cache-Control": origin ? "private, no-store" : "public, max-age=20" }) : reply({ error: "unknown stations, or the same station twice" }, 400);
  }
  if (path === "/api/timetable" && req.method === "GET") {
    const p = pairOf(url);
    if (!p) return reply({ error: "send ?from=<station>&to=<station> (ids from /api/stations)" }, 400);
    const dayParam = url.searchParams.get("day");
    const day: ServiceDay = dayParam === "weekday" || dayParam === "weekend" ? dayParam : defaultServiceDay(now);
    const s = staticSchedule(p.from, p.to, day, TIMETABLE);
    return s ? reply(s, 200, { "Cache-Control": "public, max-age=3600" }) : reply({ error: "unknown stations, or the same station twice" }, 400);
  }
  if (path === "/api/train" && req.method === "GET") {
    const t = checkTracked({ trip_id: url.searchParams.get("trip") ?? "", service_date: url.searchParams.get("date") ?? "", from: url.searchParams.get("from") ?? url.searchParams.get("to") ?? "", to: url.searchParams.get("to") ?? "" });
    if (typeof t === "string") return reply({ error: t }, 400);
    const p = progress(t, now, await loadSnapshot(db));
    return p ? reply(p, 200, { "Cache-Control": "public, max-age=20" }) : reply({ error: "that train doesn't stop there" }, 404);
  }
  if (path === "/api/weather" && req.method === "GET") {
    // Every station's weather from the National Weather Service, refreshed by the cron every two hours.
    const r = weatherReport(await loadWeather(env), now);
    const only = url.searchParams.get("station");
    if (only) {
      const s = r.stations.find((x) => x.id === only);
      if (!s) return reply({ error: "unknown station (ids from /api/stations)" }, 400);
      return reply({ ...r, stations: [s], alerts: r.alerts.filter((a) => a.stations.includes(s.id)) }, 200, { "Cache-Control": "public, max-age=300" });
    }
    return reply(r, 200, { "Cache-Control": "public, max-age=300" });
  }
  if (path === "/api/status" && req.method === "GET") {
    const s = await loadSnapshot(db);
    return reply({
      realtime: { configured: Boolean(env.TRANSIT_511_API_KEY), fetched_at: s?.fetched_at ?? null, feed_ts: s?.feed_ts ?? null, live: Boolean(s && now - s.fetched_at < 10 * 60_000), trips: s ? Object.keys(s.trips).length : 0, alerts: s?.alerts.length ?? 0 },
      timetable: { version: TIMETABLE.feed_version, valid_until: TIMETABLE.feed_end, days_left: timetableDaysLeft(now) },
      push: { configured: pushConfigured(env) },
      weather: await loadWeather(env).then((w) => ({ cells: Object.keys(w?.cells ?? {}).length, of: WEATHER_CELLS.length, updated_at: weatherReport(w, now).updated_at, alerts: w?.alerts.length ?? 0 })),
    });
  }
  if (path === "/api/review-sign-in" && req.method === "POST") {
    // App Review's demo accounts: a fresh commute every time one signs in (review.ts). The one
    // without Pro also loses any purchase a reviewer made with it, so it is never Pro on sign-in.
    const r = await reviewSignIn(env, req, async (userId, account) => {
      await leaveFamily(env, db, userId, now);
      for (const t of USER_TABLES) await db.from(t).delete().eq("user_id", userId);
      if (account === "free") await db.from("purchases").delete().eq("user_id", userId);
      const settings = normalizeSettings({
        morning: { ...newLeg("mountain_view", "san_francisco", "morning"), usual: "08:00" },
        evening: { ...newLeg("san_francisco", "mountain_view", "evening"), usual: "17:30" },
      });
      await saveSettings(db, userId, settings);
    });
    return reply(r.body, r.status);
  }
  if (path === "/api/pair" && req.method === "POST") {
    const ip = req.headers.get("CF-Connecting-IP") ?? "local";
    const key = `pairfail:${ip}`;
    const failures = Number((await env.OAUTH_KV.get(key)) ?? 0);
    if (failures >= PAIR_FAILURES_PER_WINDOW) return reply({ error: "too many wrong codes: wait ten minutes and get a new code" }, 429);
    const body = (await req.json().catch(() => ({}))) as { code?: unknown; label?: unknown };
    const code = String(body.code ?? "").replace(/\D/g, "");
    const token = randomToken(PREFIX.device);
    const { data } = code.length === 6
      ? await db.rpc("redeem_pairing_code", { p_code_hash: await sha256(code), p_token_hash: await sha256(token), p_label: String(body.label ?? "Even G2") })
      : { data: null };
    const row = Array.isArray(data) ? (data[0] as { device_id: string } | undefined) : undefined;
    if (!row) {
      await env.OAUTH_KV.put(key, String(failures + 1), { expirationTtl: PAIR_WINDOW_SEC });
      return reply({ error: "that code is wrong, used or expired: get a new one in the Headway app" }, 400);
    }
    return reply({ device_token: token, device_id: row.device_id });
  }
  const etaMatch = path.match(/^\/api\/eta\/([^/]+)$/);
  if (etaMatch && req.method === "GET") {
    const token = etaMatch[1];
    const row = await loadEtaShare(db, token);
    if (!row) return reply({ error: "share not found or expired" }, 404);
    const tracked: Tracked = { trip_id: row.trip_id, service_date: row.service_date, from: row.from_station, to: row.to_station };
    const snapshot = await loadSnapshot(db);
    const p = progress(tracked, now, snapshot);
    if (!p) return reply({ error: "train progress unavailable" }, 404);
    const stops = tripProgressStops(tracked, now, snapshot);
    if (p.arrived) {
      const exp = new Date(now + 30 * 60_000).toISOString();
      if (row.expires_at > exp) await updateEtaShareExpiry(db, row.token_hash, exp);
    }
    return reply({
      name: row.name,
      train: p.train,
      kind: p.kind,
      to: p.to.id,
      to_name: p.to.name,
      to_short: p.to.short,
      pred_arr: p.pred_arr,
      arr: p.arr,
      delay_min: p.delay_min,
      cancelled: p.cancelled,
      arrived: p.arrived,
      stops,
      updated_at: now,
      expires_at: row.expires_at,
    }, 200, { "Cache-Control": "public, max-age=15" });
  }

  if (path === "/api/widget" && req.method === "GET") {
    return reply(await widget(env, db, url, now), 200, { "Cache-Control": "private, no-store" });
  }

  const who = await caller(env, db, req);
  if (!who) return reply({ error: "sign in, or pair these glasses again" }, 401);
  const userId = who.userId;

  // ------------------------------------------------------------ identity & admin (exempt from Pro paywall)
  if (path === "/api/me" && req.method === "GET") {
    if (who.via !== "session") return reply({ error: "sign in" }, 403);
    return reply({ id: userId, email: who.email ?? null, is_admin: await isAdmin(db, userId) });
  }
  if (path === "/api/admin/overview" || path === "/api/admin/users" || path.startsWith("/api/admin/users/")) {
    try {
      await requireAdmin(db, who);
      if (path === "/api/admin/overview" && req.method === "GET") {
        const days = url.searchParams.get("days") ? Number(url.searchParams.get("days")) : 30;
        return reply(await getAdminOverview(env, db, now, days));
      }
      if (path === "/api/admin/users" && req.method === "GET") {
        const limit = url.searchParams.get("limit") ? Number(url.searchParams.get("limit")) : 500;
        return reply(await getAdminUsers(db, limit));
      }
      const m = path.match(/^\/api\/admin\/users\/([^/]+)$/);
      if (m && req.method === "GET") {
        return reply(await getAdminUserDetail(db, decodeURIComponent(m[1])));
      }
      return reply({ error: "not found" }, 404);
    } catch (e) {
      if (e instanceof AdminError) return reply({ error: e.message, code: e.code }, e.status);
      throw e;
    }
  }
  // ------------------------------------------------------------ Pro (billing.ts, appstore.ts)
  // One answer for every platform: App Store, Stripe and Google Play purchases and grants by email.
  if (path === "/api/pro" && req.method === "GET") {
    const status = await freshProStatus(env, db, userId, who.email);
    const onSale = who.via === "session" ? await offers(env).catch(() => []) : [];
    return reply({ ...status, email: who.email ?? null, offers: onSale });
  }
  if (path === "/api/appstore/transactions" && req.method === "POST") {
    if (who.via !== "session") return reply({ error: "sign in" }, 403);
    const body = (await req.json().catch(() => null)) as { transactions?: unknown } | null;
    const r = await recordTransactions(db, userId, body?.transactions);
    return reply({ ...r, ...(await proStatus(db, userId, who.email)) });
  }
  if (path === "/api/play/purchases" && req.method === "POST") {
    if (who.via !== "session") return reply({ error: "sign in" }, 403);
    try {
      const r = await recordPlayPurchases(env, db, userId, await req.json().catch(() => null));
      return reply({ ...r, ...(await proStatus(db, userId, who.email)) });
    } catch (e) {
      if (e instanceof PlayError) return reply({ error: e.message }, e.status);
      throw e;
    }
  }
  if ((path === "/api/billing/checkout" || path === "/api/billing/portal") && req.method === "POST") {
    if (who.via !== "session") return reply({ error: "sign in" }, 403);
    try {
      const body = (await req.json().catch(() => ({}))) as { plan?: unknown };
      const user = { userId, email: who.email };
      return reply({ url: path.endsWith("checkout") ? await checkout(env, db, user, body.plan) : await portal(env, db, user) });
    } catch (e) {
      if (e instanceof StripeError) return reply({ error: e.message }, e.status);
      throw e;
    }
  }
  // The web pages and the glasses need Pro; the native apps gate on the phone (billing.ts).
  if ((who.via === "device" || fromBrowser(req)) && !OPEN_WITHOUT_PRO.has(path) && !(await freshProStatus(env, db, userId, who.email)).pro) {
    return reply(proRequired(env), 402);
  }

  // ------------------------------------------------------------ session or glasses
  if (path === "/api/device" && req.method === "GET") return reply({ paired: true, via: who.via });
  if (path === "/api/me/board" && req.method === "GET") {
    const [{ settings, saved }, snapshot, tracked] = await Promise.all([loadSettings(db, userId), loadSnapshot(db), loadTracked(db, userId)]);
    const pair = pairOf(url);
    // A picked pair takes the travel mode of the leg leaving from the same station.
    const legMode = pair ? [settings.morning, settings.evening].find((l) => l?.from === pair.from)?.travel_mode : undefined;
    const b = commuteBoard(settings, now, snapshot, pair, {
      ...(validExpress ? { expressPreference: validExpress } : {}),
      ...(origin ? { origin, travelMode: travelMode ?? legMode } : {}),
    });
    if (b) b.weather = boardWeather(await loadWeather(env), b, now);
    const p = tracked ? progress(tracked, now, snapshot) : null;
    const ride = settings.on_train === "off" ? null : await loadOnTrain(env, userId);
    const on_train = ride && !(ride.dismissed_until && ride.dismissed_until > now) ? onTrainCard(ride, settings, tracked, now, snapshot) : null;
    // Their location also says when the ride they were on has reached their commute's stop.
    const done = await commuteDone(env, userId, settings, async () => [ride && !ride.dismissed_until && { trip_id: ride.trip_id, to: tracked?.trip_id === ride.trip_id ? tracked.to : undefined } || null, tracked, await loadLastRide(env, userId)], origin ?? null, now);
    return reply({ board: b, has_commute: Boolean(settings.morning || settings.evening), saved, tracked: tracked && p && !p.arrived ? { ...tracked, progress: p } : null, on_train, commute_done: commuteDoneCard(settings, done, now) });
  }
  if (path === "/api/track" && req.method === "POST") {
    const t = checkTracked((await req.json().catch(() => null)) as Partial<Tracked> | null);
    if (typeof t === "string") return reply({ error: t }, 400);
    await saveTracked(db, userId, t);
    return reply({ tracked: t, progress: progress(t, now, await loadSnapshot(db)) });
  }
  if (path === "/api/track" && req.method === "DELETE") {
    await saveTracked(db, userId, null);
    await db.from("activity_tokens").delete().eq("user_id", userId).eq("kind", "update").or(NOT_BOARD_ACTIVITY);
    return reply({ ok: true });
  }
  if (path === "/api/me/share" && req.method === "POST") {
    const tracked = await loadTracked(db, userId);
    if (!tracked) return reply({ error: "no train currently tracked" }, 400);
    const { settings } = await loadSettings(db, userId);
    const body = (await req.json().catch(() => ({}))) as { name?: string };
    const name = typeof body?.name === "string" ? body.name : settings.share_name;
    const share = await createEtaShare(db, userId, tracked, name, env.PUBLIC_URL);
    return reply(share, 201);
  }
  if (path === "/api/me/share" && req.method === "DELETE") {
    await revokeEtaShares(db, userId);
    return reply({ ok: true });
  }

  // ------------------------------------------------------------ live activity tokens
  if (path === "/api/me/activity" && req.method === "POST") {
    const body = (await req.json().catch(() => ({}))) as { token?: string; kind?: string; trip_id?: string; environment?: string };
    const token = String(body.token ?? "").trim();
    if (!token || token.length < 16) return reply({ error: "valid push token required" }, 400);
    const kind = body.kind === "start" ? "start" : body.kind === "update" ? "update" : null;
    if (!kind) return reply({ error: "kind must be start or update" }, 400);
    const environment = body.environment === "sandbox" ? "sandbox" : "production";
    const tripId = body.trip_id ? String(body.trip_id) : null;
    const { error } = await db.from("activity_tokens").upsert({
      user_id: userId,
      kind,
      token,
      trip_id: tripId,
      environment,
      updated_at: new Date().toISOString(),
    });
    if (error) return reply({ error: error.message }, 500);
    return reply({ ok: true });
  }
  if (path === "/api/me/activity" && req.method === "DELETE") {
    const body = (await req.json().catch(() => ({}))) as { token?: string };
    let q = db.from("activity_tokens").delete().eq("user_id", userId);
    if (body.token) q = q.eq("token", String(body.token).trim());
    else q = q.eq("kind", "update").or(NOT_BOARD_ACTIVITY);
    const { error } = await q;
    if (error) return reply({ error: error.message }, 500);
    return reply({ ok: true });
  }

  if (who.via !== "session") return reply({ error: "this needs the Headway app (glasses only read boards and track trains)" }, 403);

  // ------------------------------------------------------------ the train you're on
  if (path === "/api/me/on-train" && req.method === "POST") {
    const body = (await req.json().catch(() => null)) as { samples?: OnTrainSample[]; background?: boolean } | null;
    const samples = Array.isArray(body?.samples) ? body!.samples.slice(-20) : [];
    const [{ settings }, snapshot, tracked, session] = await Promise.all([loadSettings(db, userId), loadSnapshot(db), loadTracked(db, userId), loadOnTrain(env, userId)]);
    const mode = settings.on_train ?? "card";
    if (mode === "off") return reply({ on_train: null, auto_tracked: false });
    if (session?.dismissed_until && session.dismissed_until > now) return reply({ on_train: null, auto_tracked: false });

    // Off the train at their commute's stop: that leg is done for today.
    const last = samples.filter((s) => Number.isFinite(s?.lat) && Number.isFinite(s?.lon) && Number.isFinite(s?.at)).sort((a, b) => a.at - b.at).at(-1);
    if (last && Math.abs(now - last.at) <= 3 * 60_000) {
      await commuteDone(env, userId, settings, async () => [session && !session.dismissed_until && { trip_id: session.trip_id, to: tracked?.trip_id === session.trip_id ? tracked.to : undefined } || null, tracked, await loadLastRide(env, userId)], last, now);
    }

    const kept = session && !session.dismissed_until && stillOnTrain(session, samples, now, snapshot) ? session : null;
    const found = detectOnTrain(samples, now, snapshot);
    const sameTrip = kept && found && found.trip_id === kept.trip_id && found.service_date === kept.service_date;
    // A confident match replaces a tentative guess at another train; otherwise the ride holds.
    const ride = kept && found && !sameTrip && kept.confidence === "low" && found.confidence === "high" ? found : kept ?? found;
    if (!ride) {
      if (session) await saveOnTrain(env, userId, null);
      return reply({ on_train: null, auto_tracked: false });
    }
    // A low-confidence match can become high on a later fix, never the other way round.
    const confidence = sameTrip && found!.confidence === "high" ? "high" : ride.confidence;
    const next: OnTrainSession = { trip_id: ride.trip_id, service_date: ride.service_date, confidence, auto_tracked: ride === kept ? kept?.auto_tracked : undefined, saved_at: kept?.saved_at ?? now };

    let current = tracked;
    let autoTracked = false;
    const mayTrack = (mode === "auto" || mode === "background") && confidence === "high" && !next.auto_tracked && (!tracked || tracked.trip_id !== ride.trip_id);
    if (mayTrack && !tracked) {
      const card = onTrainCard(next, settings, null, now, snapshot);
      if (card) {
        current = { trip_id: card.trip_id, service_date: card.service_date, from: card.from.id, to: card.to.id };
        await saveTracked(db, userId, current);
        next.auto_tracked = true;
        autoTracked = true;
        if (body?.background && pushConfigured(env)) {
          const n: Notification = {
            key: `on_train:${card.service_date}:${card.trip_id}`, kind: "on_train", priority: true, thread: `train:${card.service_date}:${card.trip_id}`,
            title: `On train ${card.train}`,
            body: `Tracking it to ${card.to.name}, arriving ${clock(card.pred_arr)}. Not on it? Stop tracking in Headway.`,
          };
          const { data } = await db.from("push_devices").select(`id, ${PUSH_DEVICE_COLUMNS}`).eq("user_id", userId);
          await Promise.all((data ?? []).map((d) => sendPush(env, d, n)));
        }
      }
    }
    // Writes only when something changed, or to keep the session from expiring mid-ride.
    const changed = !session || session.trip_id !== next.trip_id || session.confidence !== next.confidence || Boolean(session.auto_tracked) !== Boolean(next.auto_tracked);
    if (changed || now - (session?.saved_at ?? 0) > 5 * 60_000) await saveOnTrain(env, userId, { ...next, saved_at: now });
    return reply({ on_train: onTrainCard(next, settings, current, now, snapshot), auto_tracked: autoTracked });
  }
  if (path === "/api/me/on-train" && req.method === "DELETE") {
    const session = await loadOnTrain(env, userId);
    await saveOnTrain(env, userId, { trip_id: session?.trip_id ?? "", service_date: session?.service_date ?? "", confidence: "low", dismissed_until: now + DISMISS_ON_TRAIN_MS, saved_at: now });
    return reply({ ok: true });
  }

  // "Keep alerting me today": the finished leg's alerts come back until tomorrow.
  if (path === "/api/me/commute-done" && req.method === "DELETE") {
    const done = await loadCommuteDone(env, userId);
    if (done && !done.resumed) await saveCommuteDone(env, userId, { ...done, resumed: true });
    return reply({ ok: true });
  }

  // ------------------------------------------------------------ family group
  if (path === "/api/family" || path.startsWith("/api/family/")) {
    const r = await handleFamily(req, env, db, path, who, now, reply);
    if (r) return r;
  }

  // ------------------------------------------------------------ settings
  if (path === "/api/settings" && req.method === "GET") return reply({ ...(await loadSettings(db, userId)), email: who.email ?? null });
  if (path === "/api/settings" && req.method === "PUT") {
    const body = (await req.json().catch(() => null)) as { settings?: Settings } | null;
    const issues = checkSettings(body?.settings);
    if (issues.length) return reply({ error: "the settings have problems", issues }, 422);
    const settings = normalizeSettings(body!.settings);
    await saveSettings(db, userId, settings);
    // Switching it off forgets today's finished leg too.
    if (settings.alerts.stop_when_done === false) await saveCommuteDone(env, userId, null);
    return reply({ settings, saved: true });
  }

  // ------------------------------------------------------------ glasses pairing
  if (path === "/api/pairing-code" && req.method === "POST") {
    await db.from("pairing_codes").delete().eq("user_id", userId).is("used_at", null);
    const code = pairingCode();
    const expires = new Date(now + PAIRING_CODE_TTL_MS).toISOString();
    const { error } = await db.from("pairing_codes").insert({ code_hash: await sha256(code), user_id: userId, expires_at: expires });
    if (error) return reply({ error: "couldn't make a code, try again" }, 500);
    return reply({ code, expires_at: expires });
  }
  if (path === "/api/devices" && req.method === "GET") {
    const { data } = await db.from("device_tokens").select("id, label, created_at, last_used_at").eq("user_id", userId).order("created_at");
    return reply(data ?? []);
  }
  const dev = path.match(/^\/api\/devices\/([0-9a-f-]{36})$/);
  if (dev && req.method === "DELETE") {
    await db.from("device_tokens").delete().eq("user_id", userId).eq("id", dev[1]);
    return reply({ ok: true });
  }

  // ------------------------------------------------------------ push (iPhone: APNs token in hex; Android: FCM registration token)
  if (path === "/api/push" && req.method === "GET") {
    const { data } = await db.from("push_devices").select("id, label, environment, created_at, last_seen_at, fcm_token").eq("user_id", userId).order("created_at");
    const devices = (data ?? []).map(({ fcm_token, ...d }) => ({ ...d, platform: fcm_token ? "android" : "ios" }));
    return reply({ configured: pushConfigured(env), devices });
  }
  if (path === "/api/push" && req.method === "POST") {
    const body = (await req.json().catch(() => ({}))) as { token?: string; environment?: string; label?: string; platform?: string };
    const last_seen_at = new Date().toISOString();
    // A token belongs to one phone: re-registering under another account moves it.
    if (body.platform === "android") {
      const token = String(body.token ?? "");
      if (!FCM_TOKEN.test(token)) return reply({ error: "token must be the FCM registration token" }, 400);
      const { error } = await db.from("push_devices").upsert({ user_id: userId, fcm_token: token, label: String(body.label ?? "Android phone").slice(0, 60), last_seen_at }, { onConflict: "fcm_token" });
      if (error) return reply({ error: error.message }, 500);
      return reply({ ok: true, configured: fcmConfigured(env) });
    }
    const token = String(body.token ?? "").toLowerCase();
    if (!/^[0-9a-f]{32,200}$/.test(token)) return reply({ error: "token must be the APNs device token in hex" }, 400);
    const environment = body.environment === "sandbox" ? "sandbox" : "production";
    const { error } = await db.from("push_devices").upsert({ user_id: userId, apns_token: token, environment, label: String(body.label ?? "iPhone").slice(0, 60), last_seen_at }, { onConflict: "apns_token" });
    if (error) return reply({ error: error.message }, 500);
    return reply({ ok: true, configured: apnsConfigured(env) });
  }
  if (path.startsWith("/api/push/") && path !== "/api/push/test" && req.method === "DELETE") {
    const token = decodeURIComponent(path.slice("/api/push/".length));
    if (/^[0-9a-f]{32,200}$/i.test(token)) await db.from("push_devices").delete().eq("user_id", userId).eq("apns_token", token.toLowerCase());
    else if (FCM_TOKEN.test(token)) await db.from("push_devices").delete().eq("user_id", userId).eq("fcm_token", token);
    else return reply({ error: "not a push token" }, 400);
    return reply({ ok: true });
  }
  if (path === "/api/push/test" && req.method === "POST") {
    if (!pushConfigured(env)) return reply({ error: "push isn't set up on the server yet" }, 503);
    const { data } = await db.from("push_devices").select(`id, ${PUSH_DEVICE_COLUMNS}`).eq("user_id", userId);
    if (!data?.length) return reply({ error: "no phone registered for alerts" }, 404);
    const n: Notification = { key: `test:${now}`, kind: "service", priority: true, thread: "headway-test", title: "Headway alerts work", body: "You'll hear from Headway like this when your train is late, cancelled or almost at your stop." };
    const results = await Promise.all(data.map((d) => sendPush(env, d, n)));
    return reply({ results: results.map((r) => (r.ok ? "sent" : r.reason)) });
  }

  // ------------------------------------------------------------ assistants changing settings (MCP)
  // The switch is only here, behind the rider's own session: no MCP tool can read or flip it.
  if (path === "/api/agent-access" && req.method === "GET") {
    const [edit_settings, changes] = await Promise.all([agentCanEdit(db, userId), recentAgentChanges(db, userId)]);
    return reply({ edit_settings, changes });
  }
  if (path === "/api/agent-access" && req.method === "PUT") {
    const body = (await req.json().catch(() => ({}))) as { edit_settings?: unknown };
    if (typeof body.edit_settings !== "boolean") return reply({ error: "send { edit_settings: true | false }" }, 400);
    await setAgentCanEdit(db, userId, body.edit_settings);
    return reply({ edit_settings: body.edit_settings, changes: await recentAgentChanges(db, userId) });
  }
  const undo = path.match(/^\/api\/agent-changes\/([0-9a-f-]{36})\/undo$/);
  if (undo && req.method === "POST") {
    const r = await undoAgentChange(db, userId, undo[1]);
    if (!r.ok) return reply({ error: r.error }, r.status);
    return reply({ settings: r.settings, changes: await recentAgentChanges(db, userId) });
  }

  // ------------------------------------------------------------ agent tokens (MCP)
  if (path === "/api/tokens" && req.method === "GET") {
    const { data } = await db.from("access_tokens").select("id, name, created_at, last_used_at").eq("user_id", userId).order("created_at");
    return reply(data ?? []);
  }
  if (path === "/api/tokens" && req.method === "POST") {
    const body = (await req.json().catch(() => ({}))) as { name?: string };
    const token = randomToken(PREFIX.agent);
    const { data, error } = await db.from("access_tokens").insert({ token_hash: await sha256(token), user_id: userId, name: String(body.name ?? "Assistant").slice(0, 60) }).select("id").single();
    if (error) return reply({ error: error.message }, 500);
    return reply({ id: data.id, token });
  }
  const tok = path.match(/^\/api\/tokens\/([0-9a-f-]{36})$/);
  if (tok && req.method === "DELETE") {
    await db.from("access_tokens").delete().eq("user_id", userId).eq("id", tok[1]);
    return reply({ ok: true });
  }

  // ------------------------------------------------------------ delete everything Headway keeps
  if (path === "/api/account" && req.method === "DELETE") {
    // The app sends a fresh Sign in with Apple code when the person signed in with Apple (apple.ts).
    const { apple_authorization_code } = (await req.json().catch(() => ({}))) as { apple_authorization_code?: unknown };
    const appleRevoked = await revokeIfPossible(appleKey(env), apple_authorization_code);
    // Leaving first: an owner's group goes, and the others are told.
    await leaveFamily(env, db, userId, now);
    for (const t of USER_TABLES) {
      const { error } = await db.from(t).delete().eq("user_id", userId);
      if (error) return reply({ error: `couldn't delete ${t}: ${error.message}` }, 500);
    }
    await Promise.all([saveOnTrain(env, userId, null), saveCommuteDone(env, userId, null), saveLastRide(env, userId, null)]);
    return reply({ ok: true, apple_revoked: appleRevoked });
  }

  return reply({ error: "not found" }, 404);
}
