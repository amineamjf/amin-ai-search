#!/usr/bin/env bash
# Puts the map library into the app's assets (same pinned versions as Meter Proof). Not committed to git.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/src/main/assets/map"
TMP="$(mktemp -d)"
cd "$TMP"
npm pack maplibre-gl@4.7.1 --silent >/dev/null
tar xzf maplibre-gl-4.7.1.tgz
cp package/dist/maplibre-gl.js package/dist/maplibre-gl.css "$OUT/"
rm -rf package
npm pack @mapbox/mapbox-gl-rtl-text@0.2.3 --silent >/dev/null
tar xzf mapbox-mapbox-gl-rtl-text-0.2.3.tgz
cp package/mapbox-gl-rtl-text.min.js "$OUT/rtl.js"
for f in maplibre-gl.js maplibre-gl.css rtl.js; do test -s "$OUT/$f"; done
