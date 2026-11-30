// Turns picked or dropped browser Files (including .zip archives) into Folio file entries.
import { bytesToBase64, contentTypeFor, isTextType, normalizePath, unzip } from "@folio/core";

export interface UploadFile {
  path: string;
  content?: string;
  base64?: string;
  content_type?: string;
}

const dec = new TextDecoder();

function toEntry(rawPath: string, bytes: Uint8Array, mime?: string): UploadFile {
  const path = normalizePath(rawPath);
  const type = mime && mime !== "application/octet-stream" ? mime : contentTypeFor(path);
  if (isTextType(type)) return { path, content: dec.decode(bytes), content_type: type };
  return { path, base64: bytesToBase64(bytes), content_type: type };
}

/**
 * Converts a FileList or File[] into Folio file entries. If a single `.zip` archive is given,
 * unpacks it into its constituent files; otherwise uses each file's relative path (or filename).
 */
export async function filesToEntries(list: FileList | File[]): Promise<{ files: UploadFile[]; titleHint: string }> {
  const arr = Array.from(list);
  if (!arr.length) throw new Error("No files selected.");

  if (arr.length === 1 && /\.zip$/i.test(arr[0].name)) {
    const bytes = new Uint8Array(await arr[0].arrayBuffer());
    const entries = await unzip(bytes);
    if (!entries.length) throw new Error("That .zip archive has no files.");
    const titleHint = arr[0].name.replace(/\.zip$/i, "").replace(/[-_]+/g, " ").trim() || "Imported";
    return { files: entries.map((e) => toEntry(e.path, e.data)), titleHint };
  }

  const out: UploadFile[] = [];
  for (const f of arr) {
    if (f.name === ".DS_Store") continue;
    const rel = (f as File & { webkitRelativePath?: string }).webkitRelativePath || f.name;
    const bytes = new Uint8Array(await f.arrayBuffer());
    out.push(toEntry(rel, bytes, f.type));
  }
  if (!out.length) throw new Error("No usable files selected.");
  // Strip shared top-level folder when picking a folder via webkitdirectory.
  if (out.every((e) => e.path.includes("/"))) {
    const first = out[0].path.split("/")[0];
    if (first && out.every((e) => e.path.startsWith(`${first}/`))) {
      for (const e of out) e.path = e.path.slice(first.length + 1);
    }
  }
  const firstName = arr[0].name.replace(/\.[^.]+$/, "").replace(/[-_]+/g, " ").trim() || "Imported";
  return { files: out, titleHint: firstName };
}
