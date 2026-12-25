#!/usr/bin/env bash
# Origami's Play edition to Google Play's internal testing track, from this Mac (decision #102).
#
#   scripts/play_upload.sh                 # build the signed bundle and roll it out to internal testers
#   scripts/play_upload.sh --no-build      # upload the bundle already built
#
# Play app "Origami: AI Phone Agent" (com.hejitech.kiln, app ID 4973867883773005154). Needs the
# upload key (~/Credentials/kiln/android-upload.env), the runtime and models built once
# (runtime/scripts/build_*.sh: the bundle carries them in asset packs, ~1.5 GB) and the shared
# service account key (~/Credentials/heji-play-publisher.json). Testers: the "HEJI owner" list.
set -euo pipefail
cd "$(dirname "$0")/.."

set -a; . ~/Credentials/kiln/android-upload.env; set +a
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}
AAB=apps/android/app/build/outputs/bundle/playRelease/app-play-release.aab
VERSION=$(node -p 'require("./package.json").version')

if [[ "${1:-}" != "--no-build" ]]; then
  # Minutes since 2020-01-01 UTC: always rising, like every HEJI Android app.
  VC=$(( ($(date -u +%s) - 1577836800) / 60 ))
  (cd apps/android && ./gradlew -q -Dorg.gradle.jvmargs="-Xmx8g" :app:bundlePlayRelease -PversionCode=$VC)
fi

# Like the shared play.mjs, but streaming the 1.5 GB bundle and waiting out Google's processing.
node scripts/play_upload.mjs "$AAB" internal "$VERSION"
