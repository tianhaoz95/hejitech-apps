// The timetable and the live snapshot merged into boards: the next trains between two stations,
// one train's progress, and which leg of a commute applies now. Pure functions of (timetable,
// snapshot, now), so the Worker, the glasses (offline: timetable only) and the tests agree.
import data from "./timetable.gen.json" with { type: "json" };
import { addDays, hhmm, serviceDayStart, weekdayOf, zoned } from "./time.ts";
import type {
  BoardActivityState, TravelEstimate, TravelMode,
  Board, BoardTip, BoardTrain, CatchState, Direction, ExpressPreference, Leg, LegName, RealtimeSnapshot, RealtimeTrip, ServiceAlert, ServiceDay, Settings, StaticSchedule, StaticScheduleTrain, Station, Timetable, Tracked, TrainProgress, Trip, TrainStatus,
} from "./types.ts";

export const TIMETABLE = data as Timetable;
export const STATIONS: Station[] = TIMETABLE.stations;
const MIN = 60_000;
/** A snapshot older than this is ignored (the board says "scheduled" instead of showing stale delays). */
export const LIVE_MAX_AGE_MS = 10 * MIN;
/** Trains shown on a board. */
export const BOARD_TRAINS = 8;
/** A board keeps a train this long past its time at your station (the later of scheduled and predicted): real trains run late. */
export const BOARD_LINGER_MS = 5 * MIN;

const index = new Map(STATIONS.map((s, i) => [s.id, i]));
export const station = (id: string): Station | undefined => STATIONS[index.get(id) ?? -1];
export const stationIndex = (id: string): number => index.get(id) ?? -1;
const lite = (s: Station) => ({ id: s.id, name: s.name, short: s.short });

/** Looks a station up by id, name or short name (case-insensitive; "mtn view", "Mountain View", "mountain_view"). */
export function findStation(q: string): Station | undefined {
  const k = q.trim().toLowerCase().replace(/[\s_-]+/g, " ").replace(/ (caltrain|station)$/g, "");
  return STATIONS.find((s) => s.id.replace(/_/g, " ") === k || s.name.toLowerCase() === k || s.short.toLowerCase() === k)
    ?? STATIONS.find((s) => s.name.toLowerCase().startsWith(k));
}

/** Does this service run on a date (YYYYMMDD)? */
export function serviceRuns(tt: Timetable, svc: string, date: string): boolean {
  const c = tt.services[svc];
  if (!c) return false;
  if (c.remove.includes(date)) return false;
  if (c.add.includes(date)) return true;
  if (!c.start || !c.end || date < c.start || date > c.end) return false;
  return c.days[weekdayOf(date)] === 1;
}

/** Position of a station in a trip's stop list (index into the flat array / 3), or −1. */
function stopPos(trip: Trip, stationIdx: number): number {
  for (let i = 0; i < trip.stops.length; i += 3) if (trip.stops[i] === stationIdx) return i / 3;
  return -1;
}

const platformOf = (s: Station, dir: Direction) => (dir === "N" ? s.nb : s.sb);

export function isFresh(snapshot: RealtimeSnapshot | null | undefined, now: number): snapshot is RealtimeSnapshot {
  return Boolean(snapshot && now - snapshot.fetched_at <= LIVE_MAX_AGE_MS);
}

/**
 * The live entry for a trip on a service day (a snapshot entry for another day doesn't apply).
 * The feed doesn't always say which day an update is for: then it's the run nearest the snapshot,
 * so yesterday's run of the same train never picks up today's update (exactly a day "late").
 */
export function liveTrip(snapshot: RealtimeSnapshot | null, trip: Trip, date: string): RealtimeTrip | null {
  const rt = snapshot?.trips[trip.id];
  if (!rt || !snapshot) return null;
  if (rt.start_date) return rt.start_date === date ? rt : null;
  const dayStart = serviceDayStart(date);
  const first = dayStart + trip.stops[2] * MIN, last = dayStart + trip.stops[trip.stops.length - 2] * MIN;
  return Math.abs(snapshot.fetched_at - (first + last) / 2) < 12 * 60 * MIN ? rt : null;
}

/**
 * Seconds late at stop `pos` of a trip: the stop's own update, else the nearest earlier stop's
 * (GTFS-RT propagation), else the trip's delay. Null when the feed says nothing about this trip.
 */
export function delayAt(trip: Trip, pos: number, rt: RealtimeTrip | null, dayStart: number, kind: "arr" | "dep"): number | null {
  if (!rt) return null;
  const at = (p: number): number | null => {
    const s = STATIONS[trip.stops[p * 3]];
    const u = rt.stops[platformOf(s, trip.dir) ?? ""];
    if (!u || u.skipped) return null;
    const own = p === pos ? kind : "dep";
    const sched = dayStart + trip.stops[p * 3 + (own === "arr" ? 1 : 2)] * MIN;
    const t = own === "dep" ? u.dep ?? u.arr : u.arr ?? u.dep;
    if (typeof t === "number") return Math.round(t - sched / 1000);
    return typeof u.delay === "number" ? u.delay : null;
  };
  // This stop, then earlier ones (delays propagate down the line), then the trip's own delay, then
  // the nearest later stop (the feed sometimes lists only a few stops ahead).
  for (let p = pos; p >= 0; p--) {
    const d = at(p);
    if (d !== null) return d;
  }
  if (typeof rt.delay === "number") return rt.delay;
  for (let p = pos + 1; p < trip.stops.length / 3; p++) {
    const d = at(p);
    if (d !== null) return d;
  }
  return null;
}

function skippedAt(trip: Trip, pos: number, rt: RealtimeTrip | null): boolean {
  if (!rt) return false;
  const s = STATIONS[trip.stops[pos * 3]];
  return Boolean(rt.stops[platformOf(s, trip.dir) ?? ""]?.skipped);
}

function status(delayMin: number | null, cancelled: boolean): TrainStatus {
  if (cancelled) return "cancelled";
  if (delayMin === null) return "scheduled";
  if (delayMin >= 2) return "late";
  if (delayMin <= -2) return "early";
  return "on_time";
}

export interface DepartureOptions {
  /** Keep trains that left up to this long ago (by prediction). */
  lookbackMs?: number;
  /** Keep trains until this long after the later of their scheduled and predicted time here, marked `past_due`. */
  lingerMs?: number;
  /** Don't look further ahead than this. */
  horizonMs?: number;
  limit?: number;
  /** Only trains departing at or after / before these instants (by schedule). */
  after?: number;
  before?: number;
  /** Train filter/preference: all (default), prefer_express, or express_only. */
  expressPreference?: ExpressPreference;
  /** Walk time in minutes for calculating catch info. */
  walkMinutes?: number;
  /** The rider's location: estimates the trip to the departure station (overrides walkMinutes). */
  origin?: { lat: number; lon: number } | null;
  /** How they travel from `origin` (default walk). */
  travelMode?: TravelMode;
}

/**
 * Average door-to-door speeds (m/min), detour over the straight line, and fixed minutes (to the
 * platform, parking or locking up). Rough on purpose; city averages including stops:
 * walk ~4.8 km/h, bike ~15 km/h, e-bike ~20 km/h (US pedal assist tops out at 20 mph), e-scooter
 * ~16 km/h (most are limited to 15–20 mph and slow down for kerbs), drive ~30 km/h + parking.
 */
export const TRAVEL = {
  walk: { speed: 80, detour: 1.3, extra: 1 },
  bike: { speed: 250, detour: 1.3, extra: 2 },
  ebike: { speed: 330, detour: 1.3, extra: 2 },
  scooter: { speed: 270, detour: 1.3, extra: 2 },
  drive: { speed: 500, detour: 1.4, extra: 5 },
} as const satisfies Record<TravelMode, { speed: number; detour: number; extra: number }>;

export const TRAVEL_MODES = Object.keys(TRAVEL) as TravelMode[];

export function isTravelMode(v: unknown): v is TravelMode {
  return typeof v === "string" && Object.hasOwn(TRAVEL, v);
}

/** Short words for a mode, for one-line text (glasses, pushes): "walk", "e-bike", "scooter". */
export const TRAVEL_WORD: Record<TravelMode, string> = { walk: "walk", drive: "drive", bike: "bike", ebike: "e-bike", scooter: "scooter" };

const EARTH_M = 6_371_000;

/** Great-circle distance in metres. */
export function distanceM(a: { lat: number; lon: number }, b: { lat: number; lon: number }): number {
  const rad = Math.PI / 180;
  const dLat = (b.lat - a.lat) * rad, dLon = (b.lon - a.lon) * rad;
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(a.lat * rad) * Math.cos(b.lat * rad) * Math.sin(dLon / 2) ** 2;
  return 2 * EARTH_M * Math.asin(Math.min(1, Math.sqrt(h)));
}

/**
 * Within this many metres of a station's point the rider is at the station: Caltrain platforms run
 * 200–300 m and phone fixes drift tens of metres, so someone on the platform can read 100 m+ away.
 */
export const AT_STATION_M = 250;

/**
 * Roughly how long from `origin` to the station: straight-line distance times a detour factor at an
 * average speed, plus a few fixed minutes. No routing or traffic, on purpose: it's an estimate.
 * Within AT_STATION_M it's 0 (past it, a walk never beats the other modes, so no fallback is needed).
 */
export function travelEstimate(mode: TravelMode, origin: { lat: number; lon: number }, to: { lat: number; lon: number }): TravelEstimate {
  const distance_m = Math.round(distanceM(origin, to));
  const t = TRAVEL[mode];
  const minutes = distance_m <= AT_STATION_M ? 0 : Math.min(180, Math.ceil((distance_m * t.detour) / t.speed + t.extra));
  return { mode, distance_m, minutes };
}

export function validOrigin(lat: unknown, lon: unknown): { lat: number; lon: number } | null {
  const a = Number(lat), o = Number(lon);
  if (lat == null || lon == null || lat === "" || lon === "" || !Number.isFinite(a) || !Number.isFinite(o) || Math.abs(a) > 90 || Math.abs(o) > 180) return null;
  return { lat: a, lon: o };
}

/** Computes leave-by timestamp and catch state for a train given walk time. */
export function catchInfo(
  predDep: number,
  now: number,
  walkMinutes: number,
  isFirstCatchable = false
): { leave_by: number; catch: CatchState } {
  const leave_by = predDep - walkMinutes * MIN;
  const d = (predDep - now) / MIN;
  if (d < walkMinutes / 2) return { leave_by, catch: "missed" };
  if (d < walkMinutes) return { leave_by, catch: "run" };
  return { leave_by, catch: isFirstCatchable ? "leave" : "later" };
}

/** Trains from one station to another, soonest first, with live predictions where the snapshot has them. */
export function departures(fromId: string, toId: string, now: number, snapshot: RealtimeSnapshot | null = null, opts: DepartureOptions = {}, tt: Timetable = TIMETABLE): BoardTrain[] {
  const fi = stationIndex(fromId), ti = stationIndex(toId);
  if (fi < 0 || ti < 0 || fi === ti) return [];
  const live = isFresh(snapshot, now) ? snapshot : null;
  const lookback = opts.lookbackMs ?? MIN;
  const horizon = opts.horizonMs ?? 6 * 60 * MIN;
  const today = zoned(now).date;
  const out: BoardTrain[] = [];
  for (const date of [addDays(today, -1), today, addDays(today, 1)]) {
    const dayStart = serviceDayStart(date);
    for (const trip of tt.trips) {
      if (opts.expressPreference === "express_only" && trip.kind !== "EXP") continue;
      if (!serviceRuns(tt, trip.svc, date)) continue;
      const a = stopPos(trip, fi), b = stopPos(trip, ti);
      if (a < 0 || b < 0 || a >= b) continue;
      const dep = dayStart + trip.stops[a * 3 + 2] * MIN;
      const arr = dayStart + trip.stops[b * 3 + 1] * MIN;
      if (opts.after !== undefined && dep < opts.after) continue;
      if (opts.before !== undefined && dep > opts.before) continue;
      if (dep > now + horizon || dep < now - horizon) continue;
      const rt = liveTrip(live, trip, date);
      const dd = delayAt(trip, a, rt, dayStart, "dep");
      const da = delayAt(trip, b, rt, dayStart, "arr");
      const cancelled = Boolean(rt?.cancelled) || skippedAt(trip, a, rt) || skippedAt(trip, b, rt);
      const pred_dep = dep + (dd ?? 0) * 1000;
      const pred_arr = arr + (da ?? dd ?? 0) * 1000;
      const lingering = opts.lingerMs !== undefined && !cancelled && Math.max(dep, pred_dep) >= now - opts.lingerMs;
      if (pred_dep < now - lookback && !(cancelled && dep >= now - lookback) && !lingering) continue;
      const delay_min = dd === null ? null : Math.round(dd / 60);
      out.push({
        trip_id: trip.id, train: trip.train, kind: trip.kind, dir: trip.dir, service_date: date,
        dep, arr, pred_dep, pred_arr, delay_min, status: status(delay_min, cancelled), stops_between: b - a - 1,
        ...(lingering && Math.max(dep, pred_dep) < now ? { past_due: true } : {}),
      });
    }
  }
  if (opts.expressPreference === "prefer_express") {
    out.sort((x, y) => {
      // Prioritize express trains that arrive earlier or within 5 minutes of a slower train
      if (x.kind === "EXP" && y.kind !== "EXP" && x.pred_arr <= y.pred_arr + 5 * MIN) return -1;
      if (y.kind === "EXP" && x.kind !== "EXP" && y.pred_arr <= x.pred_arr + 5 * MIN) return 1;
      return x.pred_dep - y.pred_dep || x.dep - y.dep;
    });
  } else {
    out.sort((x, y) => x.pred_dep - y.pred_dep || x.dep - y.dep);
  }

  let result = out;
  if (opts.walkMinutes !== undefined && opts.walkMinutes !== null) {
    const walk = opts.walkMinutes;
    const hasCatchable = result.some((t) => t.status !== "cancelled" && (t.pred_dep - now) / MIN >= walk / 2);
    // A board keeps what's about to leave for riders already at the platform; others hide it.
    if (hasCatchable && opts.lingerMs === undefined) {
      result = result.filter((t) => t.status === "cancelled" || (t.pred_dep - now) / MIN >= walk / 2);
    }
    let foundLeave = false;
    for (const t of result) {
      if (t.status === "cancelled") {
        t.leave_by = null;
        t.catch = null;
      } else {
        const isFirst = !foundLeave && (t.pred_dep - now) / MIN >= walk;
        const info = catchInfo(t.pred_dep, now, walk, isFirst);
        t.leave_by = info.leave_by;
        t.catch = info.catch;
        if (info.catch === "leave") foundLeave = true;
      }
    }
  }

  // Lingering trains don't use up the room for trains still to come.
  const behind = result.filter((t) => t.past_due).length;
  const finalSlice = result.slice(0, (opts.limit ?? BOARD_TRAINS) + behind);
  applyTrainInsights(finalSlice);
  return finalSlice;
}

/** Still worth comparing: not cancelled, not gone, not out of reach from where you are. */
const catchable = (t: BoardTrain) => t.status !== "cancelled" && !t.past_due && t.catch !== "missed";

/** Enriches trains with ride duration, overtaking detection, earliest arrival, and shortest ride. */
export function applyTrainInsights(trains: BoardTrain[]): BoardTrain[] {
  for (const t of trains) {
    t.ride_min = Math.round((t.pred_arr - t.pred_dep) / MIN);
    t.overtaken_by = null;
    t.overtaken_by_train = null;
    t.first_in = false;
    t.shortest = false;
  }

  const active = trains.filter(catchable);
  if (!active.length) return trains;

  let earliest = active[0];
  for (const t of active) {
    if (t.pred_arr < earliest.pred_arr) earliest = t;
  }
  earliest.first_in = true;

  let shortestTrain = active[0];
  for (const t of active) {
    if ((t.ride_min ?? Infinity) < (shortestTrain.ride_min ?? Infinity)) shortestTrain = t;
  }
  shortestTrain.shortest = true;

  for (const t1 of active) {
    const overtakers = active.filter((t2) => t2.pred_dep > t1.pred_dep && t2.pred_arr < t1.pred_arr);
    if (overtakers.length > 0) {
      overtakers.sort((a, b) => a.pred_arr - b.pred_arr);
      const best = overtakers[0];
      t1.overtaken_by = best.trip_id;
      t1.overtaken_by_train = best.train;
    }
  }

  return trains;
}

/** Computes the tip for the board when the next catchable train is overtaken by a later train. */
export function computeBoardTip(trains: BoardTrain[], walkMinutes?: number | null): BoardTip | null {
  const active = trains.filter(catchable);
  if (!active.length) return null;

  const leaveTrain = trains.find((t) => t.catch === "leave" && t.status !== "cancelled");
  const target = (leaveTrain && leaveTrain.overtaken_by)
    ? leaveTrain
    : active.find((t) => t.overtaken_by != null);

  if (!target || !target.overtaken_by) return null;

  const overtaker = active.find((t) => t.trip_id === target.overtaken_by);
  if (!overtaker) return null;

  const saves_min = Math.round((target.pred_arr - overtaker.pred_arr) / MIN);
  if (saves_min < 2) return null;

  return {
    wait_for: overtaker.train,
    wait_for_kind: overtaker.kind,
    wait_for_dep: overtaker.pred_dep,
    wait_for_arr: overtaker.pred_arr,
    instead_of: target.train,
    instead_of_arr: target.pred_arr,
    saves_min,
  };
}

/** Alerts that matter for a pair of stations: ones naming either station, plus system-wide ones. Active now. */
export function relevantAlerts(alerts: ServiceAlert[], stationIds: string[], now: number): ServiceAlert[] {
  const t = now / 1000;
  return alerts.filter((a) => (a.start === undefined || a.start <= t) && (a.end === undefined || a.end >= t))
    .filter((a) => (a.stations.length === 0 && a.routes.length === 0) || a.stations.some((s) => stationIds.includes(s)) || (a.stations.length === 0 && a.routes.length > 0));
}

export function board(fromId: string, toId: string, now: number, snapshot: RealtimeSnapshot | null, leg: LegName = "custom", tt: Timetable = TIMETABLE, opts: DepartureOptions = {}): Board | null {
  const f = station(fromId), t = station(toId);
  if (!f || !t || f.id === t.id) return null;
  const live = isFresh(snapshot, now);
  const travel = opts.origin && f.lat != null && f.lon != null ? travelEstimate(opts.travelMode ?? "walk", opts.origin, { lat: f.lat, lon: f.lon }) : null;
  if (travel) opts = { ...opts, walkMinutes: travel.minutes };
  const trains = departures(f.id, t.id, now, snapshot, { lingerMs: BOARD_LINGER_MS, ...opts }, tt);
  if (travel) for (const x of trains) x.buffer_min = x.status === "cancelled" || x.past_due ? null : Math.floor((x.pred_dep - now) / MIN) - travel.minutes;
  const tip = live ? computeBoardTip(trains, opts.walkMinutes) : null;
  return {
    from: lite(f), to: lite(t), leg, generated_at: now, live,
    trains,
    alerts: live ? relevantAlerts(snapshot!.alerts, [f.id, t.id], now) : [],
    express_preference: opts.expressPreference ?? "all",
    walk_minutes: opts.walkMinutes ?? null,
    tip,
    travel,
  };
}

/** The next `max` trains still to leave, for the "next trains" Live Activity (cancelled ones kept, so riders see them). */
export function boardActivityState(b: Board, now: number, max = 3): BoardActivityState {
  return {
    live: b.live,
    trains: b.trains.filter((t) => t.pred_dep > now).slice(0, max).map((t) => ({
      train: t.train, kind: t.kind, dep: t.pred_dep, arr: t.pred_arr, delay_min: t.delay_min, cancelled: t.status === "cancelled",
    })),
  };
}

/** Which leg applies at `now`: morning before `switch_at`, evening after (falling back to whichever is set). */
export function currentLeg(settings: Settings, now: number): { name: "morning" | "evening"; from: string; to: string; leg: Leg } | null {
  const before = zoned(now).minuteOfDay < (hhmm(settings.switch_at) ?? 12 * 60);
  const order = before ? (["morning", "evening"] as const) : (["evening", "morning"] as const);
  for (const name of order) {
    const leg = settings[name];
    if (leg) return { name, from: leg.from, to: leg.to, leg };
  }
  return null;
}

/** The commute board for now, or a custom pair when `from`/`to` are given. */
export function commuteBoard(settings: Settings | null, now: number, snapshot: RealtimeSnapshot | null, pair?: { from: string; to: string }, opts: DepartureOptions = {}): Board | null {
  if (pair) return board(pair.from, pair.to, now, snapshot, "custom", TIMETABLE, opts);
  const cur = settings ? currentLeg(settings, now) : null;
  if (!cur) return null;
  const pref = opts.expressPreference ?? cur.leg.express_preference ?? settings?.express_preference ?? "all";
  const walkMinutes = opts.walkMinutes ?? cur.leg.walk_minutes;
  const travelMode = opts.travelMode ?? cur.leg.travel_mode ?? "walk";
  return board(cur.from, cur.to, now, snapshot, cur.name, TIMETABLE, { ...opts, expressPreference: pref, walkMinutes, travelMode });
}

/** Where a train is relative to someone riding it to `to`. */
export function progress(tracked: Tracked, now: number, snapshot: RealtimeSnapshot | null, tt: Timetable = TIMETABLE): TrainProgress | null {
  const trip = tt.trips.find((t) => t.id === tracked.trip_id);
  const to = station(tracked.to);
  if (!trip || !to) return null;
  const b = stopPos(trip, stationIndex(to.id));
  if (b < 0) return null;
  const live = isFresh(snapshot, now) ? snapshot : null;
  const rt = liveTrip(live, trip, tracked.service_date);
  const dayStart = serviceDayStart(tracked.service_date);
  const arr = dayStart + trip.stops[b * 3 + 1] * MIN;
  const da = delayAt(trip, b, rt, dayStart, "arr");
  const pred_arr = arr + (da ?? 0) * 1000;
  let next: TrainProgress["next"] = null;
  let stopsLeft = 0;
  for (let p = 0; p <= b; p++) {
    const dp = delayAt(trip, p, rt, dayStart, "dep") ?? 0;
    const leave = dayStart + trip.stops[p * 3 + (p === b ? 1 : 2)] * MIN + dp * 1000;
    if (leave >= now - 30_000) {
      if (!next) {
        const s = STATIONS[trip.stops[p * 3]];
        next = { id: s.id, name: s.name, short: s.short, pred: leave };
      }
      stopsLeft++;
    }
  }
  const arrived = pred_arr < now - 30_000;
  const delay_min = da === null ? null : Math.round(da / 60);
  const from = station(tracked.from);
  const a = from ? stopPos(trip, stationIndex(from.id)) : -1;
  const departed = arrived || (a >= 0 && a < b && dayStart + trip.stops[a * 3 + 2] * MIN + (delayAt(trip, a, rt, dayStart, "dep") ?? 0) * 1000 < now - 30_000);
  return {
    trip_id: trip.id, train: trip.train, kind: trip.kind, dir: trip.dir, service_date: tracked.service_date, to: lite(to),
    next: arrived ? null : next, pred_arr, arr, delay_min, stops_left: arrived ? 0 : stopsLeft, cancelled: Boolean(rt?.cancelled),
    arrived, departed, live: Boolean(live),
  };
}

export interface EtaStopInfo {
  id: string;
  name: string;
  short: string;
  pred: number;
  status: "done" | "now" | "upcoming";
}

/** Lists the stops between from and to for an ETA share, with predicted times and progression. */
export function tripProgressStops(tracked: Tracked, now: number, snapshot: RealtimeSnapshot | null, tt: Timetable = TIMETABLE): EtaStopInfo[] {
  const trip = tt.trips.find((t) => t.id === tracked.trip_id);
  const to = station(tracked.to);
  if (!trip || !to) return [];
  const from = station(tracked.from);
  const a = from ? Math.max(0, stopPos(trip, stationIndex(from.id))) : 0;
  const b = stopPos(trip, stationIndex(to.id));
  if (b < 0 || b < a) return [];

  const live = isFresh(snapshot, now) ? snapshot : null;
  const rt = liveTrip(live, trip, tracked.service_date);
  const dayStart = serviceDayStart(tracked.service_date);

  const stops: EtaStopInfo[] = [];
  let foundCurrent = false;

  for (let p = a; p <= b; p++) {
    const isDest = p === b;
    const delaySec = delayAt(trip, p, rt, dayStart, isDest ? "arr" : "dep") ?? 0;
    const scheduledMin = trip.stops[p * 3 + (isDest ? 1 : 2)];
    const pred = dayStart + scheduledMin * MIN + delaySec * 1000;
    const s = STATIONS[trip.stops[p * 3]];
    const passed = pred < now - 30_000;

    let status: "done" | "now" | "upcoming" = "upcoming";
    if (passed) {
      status = "done";
    } else if (!foundCurrent) {
      status = "now";
      foundCurrent = true;
    }

    stops.push({
      id: s.id,
      name: s.name,
      short: s.short,
      pred,
      status,
    });
  }

  return stops;
}

/** Days until the compiled timetable runs out (rebuild it with scripts/build-timetable.mjs before then). */
export function timetableDaysLeft(now: number, tt: Timetable = TIMETABLE): number {
  const end = serviceDayStart(tt.feed_end);
  return Math.floor((end - now) / (24 * 60 * MIN));
}

/** Whether `now` (epoch ms, Pacific time) falls on a weekday or weekend service day. */
export function defaultServiceDay(now: number): ServiceDay {
  const { date } = zoned(now);
  const dow = weekdayOf(date); // 0 = Mon … 4 = Fri, 5 = Sat, 6 = Sun
  return dow >= 5 ? "weekend" : "weekday";
}

/**
 * Full published static schedule between two stations for a regular weekday or weekend service day.
 * Pure function of the compiled GTFS timetable (no live feed).
 */
export function staticSchedule(
  fromId: string,
  toId: string,
  day: ServiceDay,
  tt: Timetable = TIMETABLE,
): StaticSchedule | null {
  const from = station(fromId);
  const to = station(toId);
  if (!from || !to || from.id === to.id) return null;

  const fromIdx = stationIndex(from.id);
  const toIdx = stationIndex(to.id);
  const dir: Direction = fromIdx > toIdx ? "N" : "S";

  // Match all regular services for the requested day type (Mon–Fri vs Sat–Sun).
  const matchingSvcs = new Set<string>();
  for (const [svcId, cal] of Object.entries(tt.services)) {
    const isWeekdaySvc = cal.days[0] === 1 && cal.days[4] === 1;
    const isWeekendSvc = cal.days[5] === 1 || cal.days[6] === 1;
    if (day === "weekday" ? isWeekdaySvc : isWeekendSvc) matchingSvcs.add(svcId);
  }

  const trains: StaticScheduleTrain[] = [];
  for (const trip of tt.trips) {
    if (trip.dir !== dir || !matchingSvcs.has(trip.svc)) continue;
    const a = stopPos(trip, fromIdx);
    const b = stopPos(trip, toIdx);
    if (a < 0 || b < 0 || b <= a) continue;
    const dep_min = trip.stops[a * 3 + 2];
    const arr_min = trip.stops[b * 3 + 1];
    trains.push({
      trip_id: trip.id,
      train: trip.train,
      kind: trip.kind,
      dep_min,
      arr_min,
      duration_min: arr_min - dep_min,
      stops_between: b - a - 1,
      overtaken: false,
    });
  }

  trains.sort((x, y) => x.dep_min - y.dep_min || x.arr_min - y.arr_min);
  for (let i = 0; i < trains.length; i++) {
    for (let j = i + 1; j < Math.min(i + 6, trains.length); j++) {
      if (trains[j].arr_min < trains[i].arr_min) {
        trains[i].overtaken = true;
        break;
      }
    }
  }

  return {
    from: lite(from),
    to: lite(to),
    dir,
    day,
    feed_start: tt.feed_start,
    feed_end: tt.feed_end,
    trains,
  };
}
