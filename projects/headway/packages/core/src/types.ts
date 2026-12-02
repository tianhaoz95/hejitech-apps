// Shared shapes: the compiled timetable, a live snapshot of Caltrain's realtime feeds, a user's
// settings, and the boards every surface (glasses, iPhone, web, MCP, alert engine) shows.

import type { EtaStopInfo } from "./schedule.ts";
import type { BoardWeather } from "./weather.ts";

export type ServiceKind = "LOC" | "LTD" | "EXP" | "SCC";
export type ExpressPreference = "all" | "prefer_express" | "express_only";
/** N = toward San Francisco, S = toward San Jose / Gilroy. */
export type Direction = "N" | "S";

export interface Station {
  /** Stable id used by the API and saved settings, e.g. `mountain_view`. */
  id: string;
  name: string;
  /** Upper-case name for the glasses, ≤ 11 characters. */
  short: string;
  /** GTFS platform stop ids (northbound, southbound): realtime updates refer to these. */
  nb: string | null;
  sb: string | null;
  lat: number;
  lon: number;
}

export interface ServiceCalendar {
  /** Monday … Sunday. */
  days: number[];
  start: string | null;
  end: string | null;
  add: string[];
  remove: string[];
}

export interface Trip {
  id: string;
  train: string;
  kind: ServiceKind;
  svc: string;
  dir: Direction;
  /** Flat [stationIndex, arrivalMin, departureMin, …] in travel order; minutes after the service day's start. */
  stops: number[];
}

export interface Timetable {
  source: string;
  feed_version: string;
  feed_start: string;
  feed_end: string;
  stations: Station[];
  services: Record<string, ServiceCalendar>;
  trips: Trip[];
}

// ---------------------------------------------------------------- realtime

export interface RealtimeStop {
  /** Predicted times, epoch seconds. */
  arr?: number;
  dep?: number;
  /** Seconds late (negative: early). */
  delay?: number;
  skipped?: boolean;
}

export interface RealtimeTrip {
  cancelled?: boolean;
  /** Trip-level delay, seconds. */
  delay?: number;
  start_date?: string;
  /** Keyed by GTFS platform stop id. */
  stops: Record<string, RealtimeStop>;
}

export interface ServiceAlert {
  id: string;
  header: string;
  description: string;
  url?: string;
  /** Active period, epoch seconds (absent: open-ended). */
  start?: number;
  end?: number;
  /** Station ids it names; empty with `routes` empty: the whole system. */
  stations: string[];
  routes: string[];
  effect?: string;
}

export interface RealtimeSnapshot {
  /** When the Worker fetched it (epoch ms). */
  fetched_at: number;
  /** The feed's own timestamp (epoch seconds), when it had one. */
  feed_ts: number | null;
  trips: Record<string, RealtimeTrip>;
  alerts: ServiceAlert[];
}

// ---------------------------------------------------------------- settings

export interface Leg {
  from: string;
  to: string;
  /** Minutes from door to platform: the leave-now reminder fires this long before departure. */
  walk_minutes: number;
  /** The train you usually take, "HH:MM": the first train at or after it gets the leave-now reminder. */
  usual: string | null;
  /** When to watch this leg for alerts, "HH:MM" Pacific. */
  window: { start: string; end: string };
  /** Train filter/preference for this leg: all (default), prefer_express, or express_only. */
  express_preference?: ExpressPreference;
  /** How the rider gets to `from`: with their location, the board estimates the trip instead of walk_minutes. */
  travel_mode?: TravelMode;
}

/** How the rider gets to the station: on foot, by car, bike, e-bike or e-scooter. */
export type TravelMode = "walk" | "drive" | "bike" | "ebike" | "scooter";

/** A rough door-to-platform estimate from the rider's location (straight line × detour ÷ average speed). */
export interface TravelEstimate {
  mode: TravelMode;
  /** Straight-line distance to the departure station, metres. */
  distance_m: number;
  minutes: number;
}

export interface AlertSettings {
  delay: boolean;
  /** Minutes late before a delay alert. */
  delay_threshold: number;
  cancellation: boolean;
  service: boolean;
  leave_now: boolean;
  arrival: boolean;
  /** Minutes before arriving at the tracked train's stop. */
  arrival_minutes: number;
  /** Alert when a later-departing train arrives sooner (overtakes your train). */
  better_train: boolean;
  /** Priority only, or priority plus quiet notifications for everything else on your stations. */
  scope: AlertScope;
  /** Once your location shows you reached a leg's destination, stop that leg's alerts for the day (default true). */
  stop_when_done?: boolean;
}

/** A leg finished for the day: the rider reached its destination. Kept until the next day at most. */
export interface CommuteDone {
  /** Pacific calendar date, YYYYMMDD. */
  date: string;
  part: "morning" | "evening";
  /** epoch ms */
  at: number;
  /** The rider turned this leg's alerts back on for today: it isn't marked done again. */
  resumed?: boolean;
}

/** What the apps show while a finished leg's alerts are held back. */
export interface CommuteDoneCard {
  part: "morning" | "evening";
  to: Pick<Station, "id" | "name" | "short">;
  /** When they got there, epoch ms. */
  at: number;
  /** The end of the leg's watch window, epoch ms: alerts would have stopped then anyway. */
  until: number;
}

/**
 * `priority`: only what affects your commute (your direction, inside your watch window).
 * `all`: those, plus delays and alerts on your stations at other times or the other way, delivered quietly.
 */
export type AlertScope = "priority" | "all";

/**
 * What Headway does when your location shows you're on a train.
 * `off`: nothing. `card`: shows an in-train card with the app open; tracking is one tap.
 * `auto`: also starts tracking, with the app open. `background`: `auto`, with the app closed too (Always location).
 */
export type OnTrainMode = "off" | "card" | "auto" | "background";

export interface Settings {
  morning: Leg | null;
  evening: Leg | null;
  /** Before this time ("HH:MM") the morning leg is the default view, after it the evening one. */
  switch_at: string;
  /** Days the legs are watched for alerts, 0 = Monday … 6 = Sunday. */
  days: number[];
  alerts: AlertSettings;
  /** Global default train filter/preference: all (default), prefer_express, or express_only. */
  express_preference?: ExpressPreference;
  /** Optional first name shown on shared live ETA pages (e.g. "Sam"). Max 20 chars. */
  share_name?: string | null;
  /** What to do on detecting that you're on a train (default `card`). */
  on_train?: OnTrainMode;
}

// ---------------------------------------------------------------- boards

export type TrainStatus = "on_time" | "late" | "early" | "cancelled" | "scheduled";

export type CatchState = "later" | "leave" | "run" | "missed";

export interface BoardTrain {
  trip_id: string;
  train: string;
  kind: ServiceKind;
  dir: Direction;
  /** Service day, YYYYMMDD (trains after midnight belong to the day before). */
  service_date: string;
  /** Scheduled and predicted departure (from) and arrival (to), epoch ms. */
  dep: number;
  arr: number;
  pred_dep: number;
  pred_arr: number;
  /** Minutes late at the departure station; null when there's no live data for this train. */
  delay_min: number | null;
  status: TrainStatus;
  /** Stops between from and to, excluding both. */
  stops_between: number;
  /** When to walk out the door: pred_dep - (walk_minutes * 60_000). Set when board has walk_minutes. */
  leave_by?: number | null;
  /** Catch state relative to departure and walk time. */
  catch?: CatchState | null;
  /** With a travel estimate: minutes to spare if leaving now (negative: too late by that much). */
  buffer_min?: number | null;
  /** Ride duration in minutes: (pred_arr - pred_dep) / 60_000. */
  ride_min?: number | null;
  /** Trip id of a later-departing train that arrives sooner, if overtaken. */
  overtaken_by?: string | null;
  /** Train number of the overtaker (e.g. "511"), if overtaken. */
  overtaken_by_train?: string | null;
  /** True if this train is the earliest predicted arrival among visible trains. */
  first_in?: boolean | null;
  /** True if this train has the shortest ride among visible non-cancelled trains. */
  shortest?: boolean | null;
  /** Its time at your station has passed, but it stays listed for BOARD_LINGER_MS: real trains run late. */
  past_due?: boolean;
}

export type LegName = "morning" | "evening" | "custom";

export interface BoardTip {
  wait_for: string;
  wait_for_kind: ServiceKind;
  wait_for_dep: number;
  wait_for_arr: number;
  instead_of: string;
  instead_of_arr: number;
  saves_min: number;
}

export interface Board {
  from: Pick<Station, "id" | "name" | "short">;
  to: Pick<Station, "id" | "name" | "short">;
  leg: LegName;
  /** epoch ms */
  generated_at: number;
  /** Live data was fresh when this board was made (otherwise every time is the timetable's). */
  live: boolean;
  trains: BoardTrain[];
  alerts: ServiceAlert[];
  /** Train filter/preference applied to this board: all, prefer_express, or express_only. */
  express_preference?: ExpressPreference;
  /** Walk time in minutes to the departure station for this commute leg. */
  walk_minutes?: number | null;
  /** Faster train recommendation when your next train is overtaken. */
  tip?: BoardTip | null;
  /** Set when the board was asked from the rider's location: walk_minutes is then this estimate. */
  travel?: TravelEstimate | null;
  /** Weather at both ends (the Worker adds it; null without a fresh NWS forecast). */
  weather?: BoardWeather | null;
}

/** A train someone follows on board, from the glasses or the iPhone: arrival alerts and the track view. */
export interface Tracked {
  trip_id: string;
  service_date: string;
  from: string;
  to: string;
}

export interface TrainProgress {
  trip_id: string;
  train: string;
  kind: ServiceKind;
  dir: Direction;
  service_date: string;
  to: Pick<Station, "id" | "name" | "short">;
  /** Next station the train hasn't left yet (null once it reached `to`). */
  next: { id: string; name: string; short: string; pred: number } | null;
  pred_arr: number;
  arr: number;
  delay_min: number | null;
  stops_left: number;
  cancelled: boolean;
  arrived: boolean;
  /** The train has left the station they're tracking it from: they're on it (or missed it). */
  departed: boolean;
  live: boolean;
}

/** One train on the "next trains" Live Activity (Lock Screen / Dynamic Island). */
export interface BoardActivityTrain {
  train: string;
  kind: ServiceKind;
  /** Predicted departure and arrival, epoch ms. */
  dep: number;
  arr: number;
  delay_min: number | null;
  cancelled: boolean;
}

/** ActivityKit content state of BoardActivityAttributes; pushed by the cron, mirrored in HeadwayKit. */
export interface BoardActivityState {
  trains: BoardActivityTrain[];
  live: boolean;
}

// ---------------------------------------------------------------- on a train

/** One location fix from a phone. Goes with a request and is never stored. */
export interface OnTrainSample {
  lat: number;
  lon: number;
  /** epoch ms */
  at: number;
  /** Metres per second as reported by the phone; absent or negative: unknown. */
  speed?: number;
}

/** `high`: boarded at a station or moving faster than road traffic near the tracks, so it may start tracking. */
export type OnTrainConfidence = "high" | "low";

/** The train a rider seems to be on (kept briefly in KV: no location). */
export interface OnTrainMatch {
  trip_id: string;
  service_date: string;
  confidence: OnTrainConfidence;
}

/** What a rider on the train wants to see instead of when to leave for it. */
export interface OnTrainCard extends OnTrainMatch {
  train: string;
  kind: ServiceKind;
  dir: Direction;
  /** The last stop the train left: `from` when tracking it. */
  from: Pick<Station, "id" | "name" | "short">;
  to: Pick<Station, "id" | "name" | "short">;
  /** `commute`: your leg's destination. `terminal`: no leg matches, so the end of the line. */
  to_source: "commute" | "tracked" | "terminal";
  next: { id: string; name: string; short: string; pred: number } | null;
  pred_arr: number;
  arr: number;
  delay_min: number | null;
  stops_left: number;
  stops: EtaStopInfo[];
  /** Caltrain alerts for the stops ahead, without those naming the other direction. */
  alerts: ServiceAlert[];
  /** You're already tracking this train. */
  tracked: boolean;
  live: boolean;
}

// ---------------------------------------------------------------- static timetable

export type ServiceDay = "weekday" | "weekend";

export interface StaticScheduleTrain {
  trip_id: string;
  train: string;
  kind: ServiceKind;
  /** Minutes after midnight Pacific (may exceed 1440 for post-midnight runs). */
  dep_min: number;
  arr_min: number;
  duration_min: number;
  stops_between: number;
  /** True when a later-departing train on the same schedule reaches `to` earlier. */
  overtaken: boolean;
}

export interface StaticSchedule {
  from: Pick<Station, "id" | "name" | "short">;
  to: Pick<Station, "id" | "name" | "short">;
  dir: Direction;
  day: ServiceDay;
  feed_start: string;
  feed_end: string;
  trains: StaticScheduleTrain[];
}
