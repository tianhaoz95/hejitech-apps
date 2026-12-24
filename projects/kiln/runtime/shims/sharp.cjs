"use strict";
// Kiln: sharp (libvips) ships no Android binary, and dsh reads every image it's sent through
// sharp's metadata(). This stand-in answers metadata() for PNG and JPEG by reading their headers,
// so images that are already plain (8-bit sRGB or grey, no EXIF/ICC/XMP, within dsh's size limits)
// pass dsh's normalization untouched. Origami re-encodes every photo it sends that way (Photos.kt).
// Anything that would need decoding or re-encoding (resize, rotate, WebP, GIF, 16-bit, profiles)
// fails with a plain error, which dsh reports as an image it couldn't convert.

function unsupported(what) {
  return new Error(`sharp.${what} is not available on Android (Kiln's stand-in reads PNG and JPEG headers only)`);
}

function u32(b, i) { return ((b[i] << 24) >>> 0) + (b[i + 1] << 16) + (b[i + 2] << 8) + b[i + 3]; }
function u16(b, i) { return (b[i] << 8) + b[i + 1]; }

function png(b) {
  if (b.length < 33 || u32(b, 8) !== 13 || b.toString("latin1", 12, 16) !== "IHDR") throw new Error("malformed PNG");
  const width = u32(b, 16), height = u32(b, 20), bitDepth = b[24], colorType = b[25];
  const m = { format: "png", width, height, pages: 1, hasProfile: false };
  m.depth = bitDepth === 16 ? "ushort" : "uchar";
  m.space = colorType === 0 || colorType === 4 ? "b-w" : "srgb";
  m.channels = { 0: 1, 2: 3, 3: 3, 4: 2, 6: 4 }[colorType];
  m.hasAlpha = colorType === 4 || colorType === 6;
  let i = 8, sawEnd = false;
  while (i + 8 <= b.length) {
    const len = u32(b, i), type = b.toString("latin1", i + 4, i + 8);
    if (i + 12 + len > b.length) throw new Error("truncated PNG");
    if (type === "tRNS") m.hasAlpha = true;
    else if (type === "iCCP") { m.icc = Buffer.alloc(0); m.hasProfile = true; }
    else if (type === "eXIf") m.exif = b.subarray(i + 8, i + 8 + len);
    else if (type === "tEXt" || type === "iTXt" || type === "zTXt") m.comments = [];
    else if (type === "acTL") m.pages = Math.max(1, u32(b, i + 12));
    else if (type === "IEND") { sawEnd = true; break; }
    i += 12 + len;
  }
  if (!sawEnd) throw new Error("truncated PNG");
  if (bitDepth < 8 && colorType !== 3) m.depth = "uchar"; // sub-byte grey decodes to 8-bit
  return m;
}

function jpeg(b) {
  const m = { format: "jpeg", pages: 1, hasAlpha: false, hasProfile: false };
  let i = 2;
  while (i + 4 <= b.length) {
    if (b[i] !== 0xff) throw new Error("malformed JPEG");
    const marker = b[i + 1];
    if (marker === 0xff) { i++; continue; }
    if (marker === 0xd9 || marker === 0xda) break; // EOI / start of scan: headers are done
    if (marker >= 0xd0 && marker <= 0xd7) { i += 2; continue; }
    const len = u16(b, i + 2), body = i + 4;
    if (body + len - 2 > b.length) throw new Error("truncated JPEG");
    const tag = b.toString("latin1", body, body + Math.min(len - 2, 30));
    if (marker === 0xe1 && tag.startsWith("Exif")) m.exif = b.subarray(body, body + len - 2);
    else if (marker === 0xe1 && tag.startsWith("http://ns.adobe.com/xap")) m.xmp = Buffer.alloc(0);
    else if (marker === 0xe2 && tag.startsWith("ICC_PROFILE")) { m.icc = Buffer.alloc(0); m.hasProfile = true; }
    else if (marker === 0xed) m.iptc = Buffer.alloc(0);
    else if (marker === 0xfe) m.comments = [];
    else if ((marker >= 0xc0 && marker <= 0xcf) && marker !== 0xc4 && marker !== 0xc8 && marker !== 0xcc) {
      const precision = b[body], comps = b[body + 5];
      m.height = u16(b, body + 1); m.width = u16(b, body + 3);
      m.depth = precision === 8 ? "uchar" : "ushort";
      m.channels = comps;
      m.space = comps === 1 ? "b-w" : comps === 3 ? "srgb" : "cmyk";
    }
    i = body + len - 2;
  }
  if (m.width === undefined) throw new Error("JPEG has no frame header");
  return m;
}

function metadataOf(data) {
  const b = Buffer.isBuffer(data) ? data : Buffer.from(data.buffer, data.byteOffset, data.byteLength);
  if (b.length > 8 && b.readUInt32BE(0) === 0x89504e47) return png(b);
  if (b.length > 3 && b[0] === 0xff && b[1] === 0xd8) return jpeg(b);
  if (b.length > 12 && b.toString("latin1", 0, 4) === "RIFF" && b.toString("latin1", 8, 12) === "WEBP") return { format: "webp", pages: 1, depth: "uchar", space: "srgb", hasAlpha: false, hasProfile: false, needsDecode: true };
  if (b.length > 6 && b.toString("latin1", 0, 3) === "GIF") return { format: "gif", pages: 2, depth: "uchar", space: "srgb", hasAlpha: false, hasProfile: false, needsDecode: true };
  throw new Error("unsupported image format");
}

class Image {
  constructor(data) { this.data = data; }
  async metadata() {
    const m = metadataOf(this.data);
    if (m.needsDecode) throw unsupported(`metadata() for ${m.format}`);
    return m;
  }
  // dsh decodes once to prove the image is readable; headers were checked by metadata().
  raw() { return this; }
  async toBuffer() { return Buffer.alloc(0); }
}
for (const name of ["rotate", "toColourspace", "resize", "png", "jpeg", "webp", "gif", "flatten", "extract", "composite", "withMetadata", "keepMetadata", "toFormat"]) {
  Image.prototype[name] = function () { throw unsupported(`${name}()`); };
}

function sharp(data) {
  if (data === undefined) throw unsupported("sharp() without input");
  return new Image(data);
}
sharp.cache = () => {};
sharp.concurrency = () => 1;
sharp.simd = () => false;
sharp.versions = { kiln: "header-only" };
sharp._kilnHeaderOnly = true;
module.exports = sharp;
module.exports.default = sharp;
