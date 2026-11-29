#!/bin/sh
# Installs nolid, the command that keeps a Mac awake with the lid closed.
#
#   curl -fsSL https://tianhaoz95.github.io/hejitech-apps/nolid/install.sh | sh
#   curl -fsSL https://tianhaoz95.github.io/hejitech-apps/nolid/install.sh | sh -s -- 0.1.0    # that version
#   curl -fsSL https://tianhaoz95.github.io/hejitech-apps/nolid/install.sh | sh -s -- --user   # ~/.local/bin, no password
#
# It downloads the signed, notarized binary from the hejitech-apps GitHub release nolid-v<version>,
# checks its SHA-256, and puts it in /usr/local/bin (asks for your password) or ~/.local/bin.
# If the nolid daemon is installed, it restarts it on the new version. Remove everything with
# `nolid uninstall --all`.
set -eu

REPO="tianhaoz95/hejitech-apps"
VERSION=""
USER_INSTALL=0
for arg in "$@"; do
  case "$arg" in
    --user) USER_INSTALL=1 ;;
    -h|--help) sed -n '2,12p' "$0" 2>/dev/null || true; exit 0 ;;
    nolid-v*) VERSION="${arg#nolid-v}" ;;
    [0-9]*) VERSION="$arg" ;;
    *) echo "nolid install: unknown argument $arg" >&2; exit 2 ;;
  esac
done

say() { printf '%s\n' "$*"; }
die() { printf 'nolid install: %s\n' "$*" >&2; exit 1; }

[ "$(uname -s)" = Darwin ] || die "nolid is for macOS."
command -v curl >/dev/null || die "curl is required."

if [ -z "$VERSION" ]; then
  # The repo holds several products, so "latest release" isn't nolid's: list releases and take
  # the newest nolid-v tag.
  VERSION="$(curl -fsSL "https://api.github.com/repos/$REPO/releases?per_page=100" \
    | grep -o '"tag_name": *"nolid-v[0-9][0-9.]*"' | sed 's/.*"nolid-v\([0-9.]*\)"/\1/' \
    | sort -t. -k1,1n -k2,2n -k3,3n | tail -1)"
  [ -n "$VERSION" ] || die "couldn't find a nolid release on github.com/$REPO."
fi

ASSET="nolid-$VERSION-macos.zip"
# NOLID_DOWNLOAD_BASE: tests serve the release files locally.
URL="${NOLID_DOWNLOAD_BASE:-https://github.com/$REPO/releases/download}/nolid-v$VERSION/$ASSET"
TMP="$(mktemp -d "${TMPDIR:-/tmp}/nolid-install.XXXXXX")"
trap 'rm -rf "$TMP"' EXIT INT TERM

say "Downloading nolid $VERSION…"
curl -fsSL "$URL" -o "$TMP/$ASSET" || die "download failed: $URL"
curl -fsSL "$URL.sha256" -o "$TMP/$ASSET.sha256" || die "download failed: $URL.sha256"
(cd "$TMP" && shasum -a 256 -c "$ASSET.sha256" >/dev/null) || die "the download doesn't match its checksum; nothing was installed."
ditto -x -k "$TMP/$ASSET" "$TMP/out"
[ -x "$TMP/out/nolid" ] || die "the archive has no nolid binary."
[ "$("$TMP/out/nolid" version)" = "$VERSION" ] || die "the binary doesn't say it's $VERSION."

if [ "$USER_INSTALL" -eq 1 ]; then
  DEST="$HOME/.local/bin"
  mkdir -p "$DEST"
  install -m 755 "$TMP/out/nolid" "$DEST/nolid"
  case ":$PATH:" in *":$DEST:"*) ;; *) say "Add $DEST to your PATH (for zsh: echo 'export PATH=\"\$HOME/.local/bin:\$PATH\"' >> ~/.zshrc)." ;; esac
else
  DEST="/usr/local/bin"
  say "Installing to $DEST (your password may be needed)…"
  if [ -w "$DEST" ] 2>/dev/null; then
    install -m 755 "$TMP/out/nolid" "$DEST/nolid"
  else
    sudo mkdir -p "$DEST"
    sudo install -m 755 "$TMP/out/nolid" "$DEST/nolid"
  fi
fi

if [ -f /Library/LaunchDaemons/com.hejitech.nolid.plist ]; then
  say "Restarting the nolid daemon on $VERSION…"
  sudo "$DEST/nolid" install --refresh
fi

say ""
say "nolid $VERSION is installed: $DEST/nolid"
say ""
say "  nolid                 keep the Mac awake (lid closed too) until Ctrl-C"
say "  nolid install         the daemon: agents and your iPhone, no more passwords"
say "  nolid setup claude    Claude Code keeps the Mac awake while it works"
say "  nolid pair            pair the nolid iPhone app"
say "  nolid --help"
