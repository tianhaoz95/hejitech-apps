#!/usr/bin/env bash
# Builds what Origami Terminal (apps/android/terminal) carries, from terminal.lock:
#   terminal/src/main/jniLibs/arm64-v8a/  libproot.so, libproot-loader.so (Termux's proot and its
#                                         loader, executables shipped as lib*.so) + libtalloc2.so,
#                                         libandroid-shmem.so
#   terminal/src/main/assets/alpine.tar.gz + alpine.version   (Alpine's aarch64 minirootfs)
# All git-ignored build output; downloads are cached in runtime/.cache (git-ignored).
set -euo pipefail
cd "$(dirname "$0")/.."
RT=$PWD
T=$RT/../apps/android/terminal/src/main
CACHE=$RT/.cache
mkdir -p "$CACHE/terminal" "$T/jniLibs/arm64-v8a" "$T/assets"

source "$(dirname "${BASH_SOURCE[0]}")/termux_fetch.sh"
fetch() { # url out sha
  [[ -f "$2" ]] || curl -sfL --retry 3 -o "$2" "$1"
  echo "$3  $2" | shasum -a 256 -c - >/dev/null || { echo "!! checksum mismatch: $2" >&2; rm -f "$2"; exit 1; }
}
X=$CACHE/terminal/x; rm -rf "$X"; mkdir -p "$X"
unpack_deb() { if tar -tf "$1" >/dev/null 2>&1; then tar -xf "$1"; else ar x "$1"; fi; }
grep -v '^#' terminal.lock | while read -r kind name path sha; do
  [[ -z "$kind" ]] && continue
  case "$kind" in
    deb) out=$CACHE/terminal/$(basename "$path"); termux_fetch "$path" "$out" "$sha"
         (cd "$X" && unpack_deb "$out" && tar -xf data.tar.* && rm -f data.tar.* control.tar.* debian-binary) ;;
    rootfs) out=$CACHE/terminal/$(basename "$path"); fetch "https://dl-cdn.alpinelinux.org/alpine/latest-stable/$path" "$out" "$sha"
         cp "$out" "$T/assets/alpine.tar.gz"; basename "$path" .tar.gz > "$T/assets/alpine.version" ;;
  esac
done
U=$X/data/data/com.termux/files/usr
L=$T/jniLibs/arm64-v8a
rm -f "$L"/*.so
cp "$U/bin/proot" "$L/libproot.so"
cp "$U/libexec/proot/loader" "$L/libproot-loader.so"
cp -L "$U/lib/libtalloc.so.2" "$L/libtalloc.so.2"
cp -L "$U/lib/libandroid-shmem.so" "$L/libandroid-shmem.so"
node "$RT/scripts/rename-sonames.mjs" "$L"
ls -la "$L" "$T/assets"
