#!/usr/bin/env python3
"""Grows the `super` partition of an emulator system.img (GPT disk: vbmeta + super) in place.

The AOSP emulator image packs system, system_ext, product, vendor and system_dlkm into `super`
with ~300 MB to spare, and `adb remount` puts the writable /system overlay ("scratch") in that
spare space. Growing super gives the overlay room for the on-phone model. Only partition tables
change: the GPT entry for super, and in each copy of super's dynamic-partition (liblp) metadata the
block device size and the group limit. Partition contents, and so their verified-boot hashes,
are untouched.

  grow_super.py <system.img> <extra MiB>
"""
import binascii
import hashlib
import os
import struct
import sys

SECTOR = 512
LP_RESERVED = 4096          # LP_PARTITION_RESERVED_BYTES
LP_GEOMETRY_SIZE = 4096     # LP_METADATA_GEOMETRY_SIZE
GEOMETRY_MAGIC = 0x616C4467
HEADER_MAGIC = 0x414C5030


def die(msg):
    sys.exit(f"grow_super: {msg}")


def read_gpt(f):
    f.seek(SECTOR)
    hdr = bytearray(f.read(92))
    if hdr[:8] != b"EFI PART":
        die("no GPT header")
    entries_lba, n, esz = struct.unpack_from("<QII", hdr, 72)
    f.seek(entries_lba * SECTOR)
    entries = bytearray(f.read(n * esz))
    return hdr, entries, entries_lba, n, esz


def find_super(entries, n, esz):
    for i in range(n):
        e = entries[i * esz:(i + 1) * esz]
        if e[56:128].decode("utf-16le").rstrip("\0") == "super":
            return i
    die("no 'super' partition")


def crc(b):
    return binascii.crc32(b) & 0xFFFFFFFF


def write_gpt(f, hdr, entries, entries_lba, n, esz, total_sectors):
    entry_sectors = (n * esz + SECTOR - 1) // SECTOR
    backup_hdr_lba = total_sectors - 1
    backup_entries_lba = backup_hdr_lba - entry_sectors
    last_usable = backup_entries_lba - 1
    struct.pack_into("<I", hdr, 88, crc(entries))           # entries CRC
    # primary: my_lba=1, alternate=last sector
    struct.pack_into("<QQ", hdr, 24, 1, backup_hdr_lba)
    struct.pack_into("<Q", hdr, 48, last_usable)
    struct.pack_into("<I", hdr, 16, 0)
    struct.pack_into("<I", hdr, 16, crc(hdr[:struct.unpack_from("<I", hdr, 12)[0]]))
    f.seek(SECTOR)
    f.write(hdr)
    f.seek(entries_lba * SECTOR)
    f.write(entries)
    # backup: header in the last sector, entries just before it
    b = bytearray(hdr)
    struct.pack_into("<QQ", b, 24, backup_hdr_lba, 1)
    struct.pack_into("<Q", b, 72, backup_entries_lba)
    struct.pack_into("<I", b, 16, 0)
    struct.pack_into("<I", b, 16, crc(b[:struct.unpack_from("<I", b, 12)[0]]))
    f.seek(backup_entries_lba * SECTOR)
    f.write(entries)
    f.seek(backup_hdr_lba * SECTOR)
    f.write(b + bytes(SECTOR - len(b)))
    # the protective MBR covers the whole disk
    f.seek(0)
    mbr = bytearray(f.read(SECTOR))
    struct.pack_into("<I", mbr, 446 + 12, min(total_sectors - 1, 0xFFFFFFFF))
    f.seek(0)
    f.write(mbr)
    return last_usable


def grow_lp(f, base, new_super_bytes):
    f.seek(base + LP_RESERVED)
    geo = f.read(52)
    magic, _ = struct.unpack_from("<II", geo, 0)
    if magic != GEOMETRY_MAGIC:
        die("super has no liblp geometry")
    max_size, slots, _ = struct.unpack_from("<III", geo, 40)
    first = base + LP_RESERVED + 2 * LP_GEOMETRY_SIZE
    offsets = [first + i * max_size for i in range(2 * slots)]  # primary slots, then backup slots

    copies = []
    for off in offsets:
        f.seek(off)
        copies.append(f.read(max_size))
    if any(c != copies[0] for c in copies):
        die("the metadata slots differ; refusing to rewrite them")
    raw = copies[0]
    m, major, minor, hsz = struct.unpack_from("<IHHI", raw, 0)
    if m != HEADER_MAGIC or major != 10:
        die(f"unexpected liblp metadata {m:#x} v{major}.{minor}")
    hdr = bytearray(raw[:hsz])
    tsize = struct.unpack_from("<I", hdr, 44)[0]
    tables = bytearray(raw[hsz:hsz + tsize])
    (_, _, _), (_, _, _), (go, gn, gs), (bo, bn, bs) = [struct.unpack_from("<III", hdr, 80 + 12 * i) for i in range(4)]
    if bn != 1:
        die(f"{bn} block devices; expected 1")
    old = struct.unpack_from("<Q", tables, bo + 16)[0]
    if new_super_bytes <= old:
        die(f"super is already {old >> 20} MiB")
    struct.pack_into("<Q", tables, bo + 16, new_super_bytes)
    for i in range(gn):
        o = go + i * gs
        if struct.unpack_from("<Q", tables, o + 40)[0]:     # a capped group grows with super
            struct.pack_into("<Q", tables, o + 40, struct.unpack_from("<Q", tables, o + 40)[0] + new_super_bytes - old)
    hdr[48:80] = hashlib.sha256(tables).digest()
    hdr[12:44] = bytes(32)
    hdr[12:44] = hashlib.sha256(hdr).digest()
    for off in offsets:
        f.seek(off)
        f.write(hdr + tables)
    return old


def main():
    if len(sys.argv) != 3:
        die(__doc__.strip().splitlines()[-1].strip())
    path, extra = sys.argv[1], int(sys.argv[2]) * 1024 * 1024
    with open(path, "r+b") as f:
        hdr, entries, entries_lba, n, esz = read_gpt(f)
        i = find_super(entries, n, esz)
        start, end = struct.unpack_from("<QQ", entries, i * esz + 32)
        old_total = os.fstat(f.fileno()).st_size // SECTOR
        if any(struct.unpack_from("<Q", entries, j * esz + 40)[0] > end for j in range(n)):
            die("super isn't the last partition")
        new_total = old_total + extra // SECTOR
        f.truncate(new_total * SECTOR)                      # sparse
        entry_sectors = (n * esz + SECTOR - 1) // SECTOR
        new_end = new_total - 1 - entry_sectors - 1
        new_end -= (new_end - start + 1) % 8                # whole 4 KiB blocks
        struct.pack_into("<Q", entries, i * esz + 40, new_end)
        write_gpt(f, hdr, entries, entries_lba, n, esz, new_total)
        new_bytes = (new_end - start + 1) * SECTOR
        old = grow_lp(f, start * SECTOR, new_bytes)
    print(f"super: {old >> 20} MiB -> {new_bytes >> 20} MiB")


if __name__ == "__main__":
    main()
