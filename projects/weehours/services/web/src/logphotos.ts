// Photos on entries, as the phones keep them (docs/decisions.md 2026-10-23, App/Sources/Photos.swift):
// each picture becomes an upright JPEG no larger than 1280 px, uploaded to the household's folder of
// the `weehours` bucket (`<household>/photos/<id>.jpg`), and a `photo` entry names the entry it was
// added to. The file goes up first, so a phone that sees the entry can already fetch it. Removing a
// photo undoes its entry and deletes the file, like the app. Adding needs Pro (or the trial).
// Like the phones, the browser keeps a copy of every photo it has added or shown (Cache Storage,
// `weehours-photos`), so each is downloaded once per browser; signing out clears it.
import { t } from "./logi18n.ts";
import type { LogEvent } from "@weehours/core";
import { supabase } from "./supabase.ts";
import { photoEntry, type Household, type Photo, type Writer } from "./logmodel.ts";
import { el } from "./logui.ts";

const BUCKET = "weehours";
const MAX = 1280;   // as the phones (2048 before 1.2.16)

export interface Prepared { blob: Blob; width: number; height: number; takenAt?: Date }

/** Any image the browser can decode → an upright JPEG, longest side at most 1280 px. */
export async function prepare(file: File): Promise<Prepared> {
  let bitmap: ImageBitmap;
  try {
    bitmap = await createImageBitmap(file, { imageOrientation: "from-image" });
  } catch {
    throw new Error(`${file.name}: this browser can't open that picture (try a JPEG or PNG)`);
  }
  const scale = Math.min(1, MAX / Math.max(bitmap.width, bitmap.height));
  const width = Math.round(bitmap.width * scale), height = Math.round(bitmap.height * scale);
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  canvas.getContext("2d")!.drawImage(bitmap, 0, 0, width, height);
  bitmap.close();
  const blob = await new Promise<Blob | null>((ok) => canvas.toBlob(ok, "image/jpeg", 0.8));
  if (!blob) throw new Error(`${file.name}: couldn't convert the picture`);
  return { blob, width, height, takenAt: await exifDate(file).catch(() => undefined) };
}

/** EXIF DateTimeOriginal from a JPEG, read in local time like the app (else undefined). */
async function exifDate(file: File): Promise<Date | undefined> {
  const v = new DataView(await file.slice(0, 128 * 1024).arrayBuffer());
  if (v.getUint16(0) !== 0xffd8) return undefined;
  for (let off = 2; off + 4 < v.byteLength;) {
    const marker = v.getUint16(off), len = v.getUint16(off + 2);
    if (marker === 0xffe1 && v.getUint32(off + 4) === 0x45786966) {
      const tiff = off + 10, little = v.getUint16(tiff) === 0x4949;
      const u16 = (o: number) => v.getUint16(o, little), u32 = (o: number) => v.getUint32(o, little);
      const find = (ifd: number, tag: number) => {
        for (let i = 0, n = u16(ifd); i < n; i++) if (u16(ifd + 2 + i * 12) === tag) return ifd + 2 + i * 12;
        return -1;
      };
      const exifPtr = find(tiff + u32(tiff + 4), 0x8769);
      if (exifPtr < 0) return undefined;
      const date = find(tiff + u32(exifPtr + 8), 0x9003);
      if (date < 0) return undefined;
      const at = tiff + u32(date + 8);
      const s = String.fromCharCode(...new Uint8Array(v.buffer, at, 19));
      const m = s.match(/^(\d{4}):(\d\d):(\d\d) (\d\d):(\d\d):(\d\d)$/);
      return m ? new Date(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +m[6]) : undefined;
    }
    if ((marker & 0xff00) !== 0xff00) return undefined;
    off += 2 + len;
  }
  return undefined;
}

/** Prepare, upload and record pictures for an entry. Returns the photo entries to append. */
export async function addPhotos(w: Writer, h: Household, target: LogEvent, files: File[]): Promise<LogEvent[]> {
  const out: LogEvent[] = [];
  for (const file of files) {
    const p = await prepare(file);
    const row = photoEntry(w, h, target, p, p.takenAt);
    const key = `${h.id.toLowerCase()}/${row.fields.path}`;
    const { error } = await supabase.storage.from(BUCKET).upload(key, p.blob, { contentType: "image/jpeg", upsert: true });
    if (error) throw new Error(`Couldn't upload ${file.name}: ${error.message}`);
    await keep(key, p.blob);
    out.push(row);
  }
  return out;
}

export async function deleteFile(key: string) {
  await supabase.storage.from(BUCKET).remove([key]).catch(() => undefined);
  forget(key);
  await (await store())?.delete(cacheKey(key)).catch(() => undefined);
}

// ------------------------------------------------------------------ the local copy

const CACHE = "weehours-photos";
/** A same-origin address that only names the photo in the cache; nothing is ever fetched from it. */
const cacheKey = (key: string) => new URL(`/__photos/${key}`, location.origin).href;
const objectUrls = new Map<string, string>();

async function store(): Promise<Cache | null> {
  try { return "caches" in globalThis ? await caches.open(CACHE) : null; } catch { return null; }
}

async function keep(key: string, blob: Blob) {
  try { await (await store())?.put(cacheKey(key), new Response(blob, { headers: { "content-type": "image/jpeg" } })); } catch { /* full or private mode: just no copy */ }
  forget(key);
  objectUrls.set(key, URL.createObjectURL(blob));
}

function forget(key: string) {
  const u = objectUrls.get(key);
  if (u) { URL.revokeObjectURL(u); objectUrls.delete(key); }
}

/** Every photo kept in this browser, gone (on sign-out: the next person on this computer sees none). */
export async function clearPhotoCache() {
  for (const u of objectUrls.values()) URL.revokeObjectURL(u);
  objectUrls.clear();
  try { if ("caches" in globalThis) await caches.delete(CACHE); } catch { /* nothing kept */ }
}

/**
 * Addresses to show photos from: the browser's copy when it has one, else downloaded once (through a
 * signed URL) and kept. A photo that can't be kept still shows from its signed URL.
 */
export async function photoUrls(keys: string[]): Promise<Map<string, string>> {
  const out = new Map<string, string>();
  const cache = await store();
  const missing: string[] = [];
  for (const k of new Set(keys)) {
    const known = objectUrls.get(k);
    if (known) { out.set(k, known); continue; }
    const hit = await cache?.match(cacheKey(k)).catch(() => undefined);
    if (hit) {
      const u = URL.createObjectURL(await hit.blob());
      objectUrls.set(k, u);
      out.set(k, u);
    } else missing.push(k);
  }
  if (missing.length) {
    const signed = await signedUrls(missing);
    await Promise.all(missing.map(async (k) => {
      const url = signed.get(k);
      if (!url) return;
      try {
        const res = await fetch(url);
        if (!res.ok) throw new Error(String(res.status));
        await keep(k, await res.blob());
        out.set(k, objectUrls.get(k)!);
      } catch {
        out.set(k, url);
      }
    }));
  }
  return out;
}

const urls = new Map<string, { url: string; until: number }>();

/** Signed URLs for stored photos (the bucket is private), cached for most of their hour. */
export async function signedUrls(keys: string[]): Promise<Map<string, string>> {
  const now = Date.now();
  const missing = [...new Set(keys)].filter((k) => !(urls.get(k)?.until! > now));
  if (missing.length) {
    const { data } = await supabase.storage.from(BUCKET).createSignedUrls(missing, 3600);
    for (const d of data ?? []) if (d.signedUrl && d.path) urls.set(d.path, { url: d.signedUrl, until: now + 50 * 60_000 });
  }
  return new Map(keys.flatMap((k) => (urls.has(k) ? [[k, urls.get(k)!.url] as [string, string]] : [])));
}

/** Thumbnails for an entry's photos; each opens the picture. Images load once their URLs are signed. */
export function thumbs(photos: Photo[], open: (p: Photo) => void): HTMLElement | null {
  if (!photos.length) return null;
  const row = el("div", { class: "thumbs" });
  const imgs = photos.map((p) => {
    const img = el("img", { alt: t("Photo"), loading: "lazy", width: "64", height: "64" });
    row.append(el("button", { type: "button", class: "thumb", onclick: () => open(p), "aria-label": t("Open photo") }, img));
    return img;
  });
  void photoUrls(photos.map((p) => p.key)).then((m) => photos.forEach((p, i) => { const u = m.get(p.key); if (u) imgs[i].src = u; }));
  return row;
}

/**
 * An "add photo" button: a label around a hidden file input, so the browser's own picker opens
 * (camera or library on a phone). `allowed` runs first; returning false keeps the picker shut.
 */
export function photoButton(label: string | Node, cls: string, allowed: () => boolean, onFiles: (files: File[]) => void, aria?: string) {
  const input = el("input", { type: "file", accept: "image/*", multiple: true, class: "visually-hidden" });
  input.addEventListener("click", (ev) => { if (!allowed()) ev.preventDefault(); });
  input.addEventListener("change", () => {
    const files = [...(input.files ?? [])];
    input.value = "";
    if (files.length) onFiles(files);
  });
  return el("label", { class: `btn ${cls} filebtn`, ...(aria ? { "aria-label": aria } : {}) }, label, input);
}
