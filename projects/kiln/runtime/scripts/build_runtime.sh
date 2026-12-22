#!/usr/bin/env bash
# Builds the agent runtime Kiln's Android app carries:
#   apps/android/app/src/main/jniLibs/arm64-v8a/   libnode.so (Termux's Node 24) + its libraries
#   apps/android/app/src/main/assets/runtime.zip   dsh for android-arm64, Kiln's shims, preload, profile
#   apps/android/app/src/main/assets/runtime.version
# All three are git-ignored build output. Needs: node/npm, curl, shasum, zip, the Android NDK
# (ANDROID_NDK_HOME, or the newest under ~/Library/Android/sdk/ndk). Cached downloads live in
# runtime/.cache (git-ignored).
#
#   runtime/scripts/build_runtime.sh            build (skips steps whose inputs did not change)
#   runtime/scripts/build_runtime.sh --clean    start over
set -euo pipefail
cd "$(dirname "$0")/.."
RT=$PWD
APP=$RT/../apps/android/app/src/main
CACHE=$RT/.cache
[[ "${1:-}" == "--clean" ]] && rm -rf "$CACHE"
mkdir -p "$CACHE/debs" "$APP/jniLibs/arm64-v8a" "$APP/assets"

NDK=${ANDROID_NDK_HOME:-$(ls -d "$HOME"/Library/Android/sdk/ndk/* 2>/dev/null | sort -V | tail -1)}
case "$(uname -s)" in Darwin) HOST=darwin-x86_64 ;; *) HOST=linux-x86_64 ;; esac
CC=$NDK/toolchains/llvm/prebuilt/$HOST/bin/clang
[[ -x "$CC" ]] || { echo "!! Android NDK not found (set ANDROID_NDK_HOME)" >&2; exit 1; }

echo "== Node for Android (Termux packages, checked against node.lock)"
grep -v '^#' node.lock | while read -r name file sha; do
  [[ -z "$name" ]] && continue
  deb=$CACHE/debs/$(basename "$file")
  [[ -f "$deb" ]] || curl -sfL --retry 3 -o "$deb" "https://packages.termux.dev/apt/termux-main/$file"
  echo "$sha  $deb" | shasum -a 256 -c - >/dev/null || { echo "!! checksum mismatch: $deb" >&2; rm -f "$deb"; exit 1; }
done
X=$CACHE/termux; rm -rf "$X"; mkdir -p "$X"
# A .deb is an ar archive: macOS's bsdtar reads it, GNU tar doesn't; GNU ar reads it, macOS's ar doesn't.
unpack_deb() { if tar -tf "$1" >/dev/null 2>&1; then tar -xf "$1"; else ar x "$1"; fi; }
for deb in "$CACHE"/debs/*.deb; do (cd "$X" && unpack_deb "$deb" && tar -xf data.tar.* && rm -f data.tar.* control.tar.* debian-binary); done
U=$X/data/data/com.termux/files/usr
LIBS=$APP/jniLibs/arm64-v8a
rm -f "$LIBS"/*.so
cp "$U/bin/node" "$LIBS/libnode.so"
for f in libz.so.1 libcares.so libsqlite3.so libcrypto.so.4 libssl.so.4 libicui18n.so.79 libicuuc.so.79 libicudata.so.79 libc++_shared.so; do
  cp -L "$U/lib/$f" "$LIBS/$f"
done
node scripts/rename-sonames.mjs "$LIBS"

echo "== dsh for android-arm64"
STAGE=$CACHE/stage; rm -rf "$STAGE"; mkdir -p "$STAGE"
cp package.json "$STAGE/"; [[ -f package-lock.json ]] && cp package-lock.json "$STAGE/"
(cd "$STAGE" && npm install --os=android --cpu=arm64 --ignore-scripts --no-audit --no-fund --omit=dev >/dev/null)
NM=$STAGE/node_modules

echo "== Android patches"
# 1. node-addon-require-builtin ships no Android binary; Node's --expose-internals gives the same access.
cp shims/require-builtin.js "$NM/node-addon-require-builtin/lib/index.js"
# 2. dsh's flock addon, built from its own published C source with the NDK.
SYS=$NM/@deepseek-ai/node-addon-system
mkdir -p "$SYS/android"
"$CC" --target=aarch64-linux-android26 -O2 -shared -fPIC -I"$U/include/node" "$SYS/src/flock.c" -o "$SYS/android/system.node"
node patches/patch-flock.mjs "$SYS/lib/flock.js"

echo "== Prune what the phone never loads"
find "$NM" \( -name '*.map' -o -name '*.d.ts' -o -name '*.d.mts' -o -name '*.d.cts' -o -name 'README*' -o -name 'CHANGELOG*' -o -name '*.i18n.yaml' \) -type f -delete
find "$NM" -type d \( -name docs -o -name test -o -name tests -o -name __tests__ -o -name example -o -name examples \) -prune -exec rm -rf {} +
# Prebuilt binaries for other platforms (node-pty, LibreOffice kit, …) can't load on Android.
find "$NM" -type d -name prebuilds -prune -exec rm -rf {} +
# TypeScript sources next to built lib/ folders.
for d in "$NM"/@deepseek-ai/*; do [[ -d "$d/lib" && -d "$d/src" && "$d" != "$SYS" ]] && rm -rf "$d/src"; done

echo "== Pack runtime.zip"
PKG=$CACHE/pkg; rm -rf "$PKG"; mkdir -p "$PKG/home/profiles/kiln"
mv "$NM" "$PKG/node_modules"
cp kiln-preload.mjs "$PKG/"
cp profile/package.json profile/cordis.patch.yml "$PKG/home/profiles/kiln/"
VERSION=$(node -p "require('$PKG/node_modules/@deepseek-ai/dsh/package.json').version")-$( (cat node.lock package.json profile/* kiln-preload.mjs shims/* patches/*; find "$PKG/node_modules" -type f | sort) | shasum | cut -c1-12)
echo "$VERSION" > "$PKG/runtime.version"
rm -f "$APP/assets/runtime.zip"
(cd "$PKG" && zip -qr -9 "$APP/assets/runtime.zip" .)
echo "$VERSION" > "$APP/assets/runtime.version"
du -sh "$PKG/node_modules" "$APP/assets/runtime.zip" "$LIBS"
echo "runtime $VERSION"
