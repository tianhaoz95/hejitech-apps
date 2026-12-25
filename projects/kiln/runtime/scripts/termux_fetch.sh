# Termux packages, by pool path, from packages.termux.dev or its mirrors (sourced by build_*.sh).
# Every file is pinned by SHA-256 in a lock file, so any mirror is as good as the main server:
# GitHub's runners were refused by packages.termux.dev for hours on 2026-12-25 (curl exit 22).
TERMUX_MIRRORS=(
  https://packages.termux.dev/apt/termux-main
  https://packages-cf.termux.dev/apt/termux-main
  https://grimler.se/termux/termux-main
  https://mirror.accum.se/mirror/termux.dev/termux-main
)

# termux_fetch <pool path> <out> <sha256>: downloads once (kept in the cache), checks the hash.
termux_fetch() {
  local pool=$1 out=$2 sha=$3 m
  if [[ ! -f "$out" ]]; then
    for m in "${TERMUX_MIRRORS[@]}"; do
      curl -sSfL --retry 3 --connect-timeout 20 -o "$out.part" "$m/$pool" && mv "$out.part" "$out" && break
      echo "   (no $pool from $m, trying the next mirror)" >&2
    done
    rm -f "$out.part"
    [[ -f "$out" ]] || { echo "!! $pool: no Termux mirror served it" >&2; exit 1; }
  fi
  echo "$sha  $out" | shasum -a 256 -c - >/dev/null || { echo "!! checksum mismatch: $out" >&2; rm -f "$out"; exit 1; }
}
