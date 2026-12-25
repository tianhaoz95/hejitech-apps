// Line icons for the web log, drawn to sit next to the iPhone app's SF Symbols (24 px grid, 2 px
// strokes in currentColor). `filled` ones are solid shapes, like the app's heart and moon.
const paths: Record<string, string> = {
  bottle: '<path d="M9.5 2.5h5M10.5 2.5v2.8L8 8.6V19a2.5 2.5 0 0 0 2.5 2.5h3A2.5 2.5 0 0 0 16 19V8.6l-2.5-3.3V2.5"/><path d="M8 12.5h8M8 16h8"/>',
  heart: '<path d="M12 20.5s-7.5-4.6-7.5-10.4A4.2 4.2 0 0 1 12 7.4a4.2 4.2 0 0 1 7.5 2.7c0 5.8-7.5 10.4-7.5 10.4z"/>',
  drop: '<path d="M12 3.2s6 6.4 6 10.9a6 6 0 0 1-12 0c0-4.5 6-10.9 6-10.9z"/>',
  moon: '<path d="M19.5 14.6A7.8 7.8 0 0 1 9.4 4.5a7.8 7.8 0 1 0 10.1 10.1z"/>',
  sun: '<circle cx="12" cy="12" r="4"/><path d="M12 2.5v2M12 19.5v2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M2.5 12h2M19.5 12h2M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4"/>',
  pump: '<path d="M12 3.5s5 5.3 5 9.2a5 5 0 0 1-10 0c0-3.9 5-9.2 5-9.2z"/><path d="M12 10.5v4.4M9.8 12.7h4.4"/>',
  spoon: '<ellipse cx="12" cy="7.5" rx="3.6" ry="4.6"/><path d="M12 12.1v9.4"/>',
  ruler: '<path d="M3.5 16.5 16.5 3.5l4 4-13 13z"/><path d="M7.5 12.5l2 2M10.5 9.5l2 2M13.5 6.5l2 2"/>',
  note: '<path d="M6 3.5h8.5L18.5 7.5v13H6z"/><path d="M9 11.5h6.5M9 15.5h6.5"/>',
  sparkle: '<path d="M12 3.5l2 5.6 5.5 2.4-5.5 2.4-2 5.6-2-5.6-5.5-2.4 5.5-2.4z"/>',
  timer: '<circle cx="12" cy="13.5" r="7.5"/><path d="M12 9.5v4l2.6 2M9.5 2.5h5"/>',
  camera: '<path d="M4 8h3.2l1.8-2.8h6L16.8 8H20v11.5H4z"/><circle cx="12" cy="13.5" r="3.4"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  more: '<circle cx="6" cy="12" r="1.3"/><circle cx="12" cy="12" r="1.3"/><circle cx="18" cy="12" r="1.3"/>',
  people: '<circle cx="9" cy="8.5" r="3.3"/><path d="M3 19.5a6 6 0 0 1 12 0"/><circle cx="16.8" cy="9.3" r="2.4"/><path d="M16.3 14.1a4.8 4.8 0 0 1 4.9 4.9"/>',
  question: '<path d="M4.5 5.5h15v10.5H11l-4.5 3.8V16H4.5z"/><path d="M10.2 8.9a1.9 1.9 0 1 1 2.6 1.8c-.5.2-.8.6-.8 1.1v.4M12 14.2h.01"/>',
  clock: '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 2"/>',
  bell: '<path d="M6.5 16.5V11a5.5 5.5 0 0 1 11 0v5.5l1.5 1.5H5z"/><path d="M10 20.5a2 2 0 0 0 4 0"/>',
  now: '<path d="M17 15.6A6.8 6.8 0 0 1 8.4 7a6.8 6.8 0 1 0 8.6 8.6z"/><path d="M17.5 3.5l.8 2 2 .8-2 .8-.8 2-.8-2-2-.8 2-.8z"/>',
  list: '<rect x="3.5" y="4.5" width="17" height="15" rx="2.5"/><path d="M7.5 9h9M7.5 12h9M7.5 15h6"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M12 2.8l1.6 2.3 2.7-.6.6 2.7 2.3 1.6-1.4 2.4 1.4 2.4-2.3 1.6-.6 2.7-2.7-.6L12 21.2l-1.6-2.3-2.7.6-.6-2.7-2.3-1.6L6.2 12 4.8 9.6l2.3-1.6.6-2.7 2.7.6z"/>',
  chevron: '<path d="M7 9.5l5 5 5-5"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  close: '<path d="M6.5 6.5l11 11M17.5 6.5l-11 11"/>',
  kick: '<path d="M8 3.5c1.5 3 1.2 6-.5 8.5-1.6 2.4-1.4 5.3 1 7a4.4 4.4 0 0 0 6-1c1.3-1.8 3.5-2.4 5.5-2"/><circle cx="18.5" cy="6.5" r="1.6"/>',
  undo: '<path d="M9 7.5 4.5 12 9 16.5"/><path d="M4.5 12h10a5 5 0 0 1 0 10h-2"/>',
  pencil: '<path d="M4 20l1-4.5L15.5 5a2.1 2.1 0 0 1 3 3L8 18.5z"/><path d="M13.5 7l3 3"/>',
  bath: '<path d="M3.5 12h17v2.5a5 5 0 0 1-5 5h-7a5 5 0 0 1-5-5z"/><path d="M6 12V6.2a2.2 2.2 0 0 1 4.3-.7M7.5 19.5l-1 2M16.5 19.5l1 2"/>',
  lotion: '<path d="M9 8.5h6l1 2.5v8.5a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2V11z"/><path d="M10.5 8.5V5.5h3v3M13.5 5.5h2.5v-2h-5.5"/>',
  tooth: '<path d="M7.6 4.2c1.5-.8 2.9-.2 4.4.6 1.5-.8 2.9-1.4 4.4-.6 2.6 1.5 2.2 5.3 1.2 7.8-.7 1.8-.9 3.5-1.3 5.6-.3 1.6-.8 2.9-1.8 2.9-1.5 0-1.2-4.2-2.5-4.2s-1 4.2-2.5 4.2c-1 0-1.5-1.3-1.8-2.9-.4-2.1-.6-3.8-1.3-5.6-1-2.5-1.4-6.3 1.2-7.8z"/>',
  potty: '<path d="M5 9.5h14a7 7 0 0 1-14 0z"/><path d="M9 16v4.5h6V16M7 9.5V5.5h10v4"/>',
  pill: '<rect x="3" y="8.2" width="18" height="7.6" rx="3.8" transform="rotate(-45 12 12)"/><path d="M9.3 9.3l5.4 5.4"/>',
  thermo: '<path d="M10 14.2V5a2 2 0 0 1 4 0v9.2a4 4 0 1 1-4 0z"/><path d="M12 9v7"/>',
  syringe: '<path d="M14.5 3.5l6 6M17.5 6.5l-9.8 9.8-3.2.7.7-3.2L15 4M3.5 20.5l2.3-2.3M10.5 9.5l2 2M8 12l2 2"/>',
  cross: '<path d="M9.5 3.5h5v6h6v5h-6v6h-5v-6h-6v-5h6z"/>',
  symptom: '<path d="M12 3.5 21 19.5H3z"/><path d="M12 9.5v4.5M12 17h.01"/>',
  ball: '<circle cx="12" cy="12" r="8.5"/><path d="M3.8 9.5c3.5 1.5 8.5 1.5 16.4 0M5 17c3.5-2 10.5-2 14 0M12 3.5c-2.5 3-2.5 14 0 17"/>',
  walk: '<circle cx="13" cy="4.5" r="1.8"/><path d="M10 21l2-6 3 3v3M12 15l-.5-5 3 2.5 3 .5M11.5 10l-3.5 1.5-1 3.5"/>',
  tummy: '<circle cx="7" cy="9" r="2.6"/><path d="M3 15.5h18M9.5 11.5c3-1.5 7-1.2 10.5 1.5v2.5"/>',
};
const filled = new Set(["heart", "moon", "drop", "now"]);

/** An inline SVG icon, hidden from screen readers (the label next to it says what it is). */
export function icon(name: string, cls = "ic"): HTMLSpanElement {
  const span = document.createElement("span");
  span.className = cls;
  span.setAttribute("aria-hidden", "true");
  const fill = filled.has(name) ? 'fill="currentColor" stroke="none"' : 'fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"';
  span.innerHTML = `<svg viewBox="0 0 24 24" ${fill}>${paths[name] ?? paths.sparkle}</svg>`;
  return span;
}

/** The icon an entry type shows in tiles and the timeline. */
export function typeIcon(type: string): string {
  if (type.startsWith("feed.bottle")) return "bottle";
  if (type.startsWith("feed.breast")) return "heart";
  if (type.startsWith("feed.solids")) return "spoon";
  if (type.startsWith("pump")) return "pump";
  if (type.startsWith("diaper")) return "drop";
  if (type === "sleep.end") return "sun";
  if (type.startsWith("sleep")) return "moon";
  if (type === "weight" || type === "height" || type === "head") return "ruler";
  if (type === "note") return "note";
  if (type === "duty") return "people";
  if (type === "movement" || type === "kick_count") return "kick";
  return categoryIcons[type]?.[0] ?? categoryIcons[type.split(".")[0]]?.[0] ?? "sparkle";
}

/** A tracked category's icon and tint (feed, diaper, sleep, other), for Settings → Tracking and the Now tiles. */
const categoryIcons: Record<string, [string, string]> = {
  bottle: ["bottle", "feed"], breast: ["heart", "feed"], pumping: ["pump", "feed"], solids: ["spoon", "feed"],
  diaper: ["drop", "diaper"], sleep: ["moon", "sleep"], growth: ["ruler", "other"], movement: ["kick", "sleep"],
  bath: ["bath", "diaper"], lotion: ["lotion", "diaper"], toothbrush: ["tooth", "diaper"], potty: ["potty", "diaper"],
  teething: ["tooth", "feed"], medication: ["pill", "feed"], symptom: ["symptom", "feed"], temperature: ["thermo", "feed"],
  doctor: ["cross", "feed"], vaccination: ["syringe", "feed"],
  tummy_time: ["tummy", "other"], play: ["ball", "other"], walk: ["walk", "other"],
};
categoryIcons.tooth_brushing = categoryIcons.toothbrush;
categoryIcons.doctor_visit = categoryIcons.doctor;
export const categoryIcon = (id: string): [string, string] => categoryIcons[id] ?? ["sparkle", "other"];
