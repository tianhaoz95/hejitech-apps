#!/usr/bin/env bash
# Builds the nolid binary for release: universal (Apple silicon + Intel), version stamped from
# apps/ios/project.yml (or --version), Developer ID signed with the hardened runtime, notarized,
# then zipped with a SHA-256 next to it:
#   build/cli/nolid-<version>-macos.zip   build/cli/nolid-<version>-macos.zip.sha256
#
#   scripts/build_cli.sh                    # sign + notarize when the identity and key are there
#   scripts/build_cli.sh --unsigned         # local check: build, stamp and zip only
#   scripts/build_cli.sh --version 0.1.0
# Notarization: FA_KEY_LOCATION (or ASC_KEY_PATH), FA_ASC_KEY_ID, FA_ASC_ISSUER_ID.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CLI="$ROOT/cli"
OUT="$ROOT/build/cli"
VERSION="" UNSIGNED=0
while [ $# -gt 0 ]; do
  case "$1" in
    --version) VERSION="${2:?}"; shift ;;
    --unsigned) UNSIGNED=1 ;;
    *) echo "!! unknown argument $1" >&2; exit 2 ;;
  esac
  shift
done
[ -n "$VERSION" ] || VERSION="$(sed -nE 's/^[[:space:]]*MARKETING_VERSION:[[:space:]]*"?([0-9.]+)"?.*/\1/p' "$ROOT/apps/ios/project.yml" | head -1)"
[ -n "$VERSION" ] || { echo "!! no version" >&2; exit 1; }
echo "==> nolid $VERSION"

VERSION_FILE="$CLI/Sources/nolid/System.swift"
cp "$VERSION_FILE" "$OUT.version-backup" 2>/dev/null || { mkdir -p "$OUT"; cp "$VERSION_FILE" "$OUT.version-backup"; }
trap 'mv "$OUT.version-backup" "$VERSION_FILE"' EXIT
sed -i '' -E "s/static let current = \"[^\"]*\"/static let current = \"$VERSION\"/" "$VERSION_FILE"

(cd "$CLI" && swift build -c release --arch arm64 --arch x86_64)
BIN="$CLI/.build/apple/Products/Release/nolid"
[ -f "$BIN" ] || BIN="$(cd "$CLI" && swift build -c release --arch arm64 --arch x86_64 --show-bin-path)/nolid"
rm -rf "$OUT"; mkdir -p "$OUT"
cp "$BIN" "$OUT/nolid"
lipo -info "$OUT/nolid"
[ "$("$OUT/nolid" version)" = "$VERSION" ] || { echo "!! the binary says $("$OUT/nolid" version), not $VERSION" >&2; exit 1; }

ZIP="$OUT/nolid-$VERSION-macos.zip"
if [ "$UNSIGNED" -eq 0 ]; then
  IDENTITY="${FA_MAC_IDENTITY:-$(security find-identity -v -p codesigning 2>/dev/null | grep "Developer ID Application" | head -1 | sed 's/.*"\(.*\)".*/\1/')}"
  [ -n "$IDENTITY" ] || { echo "!! no Developer ID Application identity (use --unsigned for a local check)" >&2; exit 1; }
  echo "==> signing with $IDENTITY"
  codesign --force --options runtime --timestamp --identifier com.hejitech.nolid.cli --sign "$IDENTITY" "$OUT/nolid"
  codesign --verify --strict --verbose=2 "$OUT/nolid"
  (cd "$OUT" && rm -f "$ZIP" && zip -q -X "$ZIP" nolid)
  KEY="${ASC_KEY_PATH:-${FA_KEY_LOCATION:-}}"
  [ -f "$KEY" ] && [ -n "${FA_ASC_KEY_ID:-${ASC_KEY_ID:-}}" ] && [ -n "${FA_ASC_ISSUER_ID:-${ASC_ISSUER_ID:-}}" ] || { echo "!! notarization needs FA_KEY_LOCATION, FA_ASC_KEY_ID, FA_ASC_ISSUER_ID" >&2; exit 1; }
  echo "==> notarizing (a bare binary can't be stapled; Gatekeeper checks the ticket online)"
  xcrun notarytool submit "$ZIP" --key "$KEY" --key-id "${FA_ASC_KEY_ID:-${ASC_KEY_ID:-}}" --issuer "${FA_ASC_ISSUER_ID:-${ASC_ISSUER_ID:-}}" --wait --timeout 30m | tee "$OUT/notary.log"
  grep -q "status: Accepted" "$OUT/notary.log" || { echo "!! notarization was not accepted" >&2; exit 1; }
else
  (cd "$OUT" && rm -f "$ZIP" && zip -q -X "$ZIP" nolid)
fi
(cd "$OUT" && shasum -a 256 "$(basename "$ZIP")" > "$(basename "$ZIP").sha256")
cat "$ZIP.sha256"
echo "==> $ZIP"
