#!/usr/bin/env bash
# Downloads the Geofabrik extracts and merges them into one PBF for the importer and Valhalla (which should not be fed several
# overlapping files). Runs in the osm-merge container (deploy/Dockerfile.osm); objects present in both extracts are kept once.
#   osm-merge              download (only if newer) and merge into /data/osm/$OSM_MERGED
#   osm-merge --valhalla   the same, then copy the result into Valhalla's volume (/valhalla)
# Data © OpenStreetMap contributors, ODbL 1.0.
set -euo pipefail
cd /data/osm
OUT="${OSM_MERGED:-manotu-region.osm.pbf}"
files=()
for region in ${OSM_REGIONS:-malaysia-singapore-brunei thailand}; do
  f="$region-latest.osm.pbf"; url="https://download.geofabrik.de/asia/$f"
  if [[ -f "$f" ]]; then
    curl -fsSL --retry 3 -z "$f" -R -o "$f.tmp" "$url"
    if [[ -s "$f.tmp" ]]; then mv "$f.tmp" "$f"; else rm -f "$f.tmp"; fi
  else
    curl -fsSL --retry 3 -R -o "$f.tmp" "$url"; mv "$f.tmp" "$f"
  fi
  echo "$(curl -fsSL --retry 3 "$url.md5" | cut -d' ' -f1)  $f" | md5sum -c -
  files+=("$f")
done
# Extracts cut at different times can hold two versions of one object, which osmium would keep as duplicates.
stamps="$(for f in "${files[@]}"; do osmium fileinfo -g header.option.osmosis_replication_timestamp "$f"; done | sort -u)"
[[ "$(wc -l <<<"$stamps")" == 1 ]] || { echo "Extracts have different timestamps; retry later:" >&2; echo "$stamps" >&2; exit 1; }
# Motorcycles are banned from Thai motorways and expressways, but some sections have no motorcycle tag (Valhalla then allows them)
# or say yes. Close every main carriageway. Ramps (motorway_link) stay as mapped: riders use them to reach ordinary roads before the
# toll gate (WikiProject Thailand, default access restrictions). Not for Malaysia, where motorcycles are allowed.
for i in "${!files[@]}"; do
  [[ "${files[$i]}" == thailand-latest.osm.pbf ]] || continue
  tmp="$(mktemp -d)"
  osmium tags-filter -R --no-progress -f opl -o "$tmp/ways.opl" "${files[$i]}" w/highway=motorway w/motorroad=yes
  # Bumps the version (second field) so the change replaces the original way.
  awk '
    /[T,]highway=[a-z]+_link([, ]|$)/ || /[T,]motorcycle=no([, ]|$)/ { next }
    /[T,]motorcycle=/ && !/[T,]highway=motorway([, ]|$)/ { next }
    { $2 = "v" (substr($2, 2) + 1)
      if (match($0, /[T,]motorcycle=[^, ]*/)) $0 = substr($0, 1, RSTART) "motorcycle=no" substr($0, RSTART + RLENGTH)
      else sub(/ T/, " Tmotorcycle=no,")
      print }' "$tmp/ways.opl" > "$tmp/fix.opl"
  echo "Thailand: motorcycle=no set on $(wc -l < "$tmp/fix.opl") of $(wc -l < "$tmp/ways.opl") motorway sections"
  if [[ -s "$tmp/fix.opl" ]]; then
    osmium cat --no-progress -f osc -o "$tmp/fix.osc" "$tmp/fix.opl"
    osmium apply-changes --no-progress -f pbf -o "$tmp/thailand.osm.pbf" "${files[$i]}" "$tmp/fix.osc"
    files[$i]="$tmp/thailand.osm.pbf"
  fi
done
osmium merge --no-progress --overwrite -f pbf -o "$OUT.tmp" "${files[@]}"
mv "$OUT.tmp" "$OUT"
ls -l "$OUT"; echo "Data timestamp: $stamps"
if [[ "${1:-}" == "--valhalla" ]]; then cp "$OUT" /valhalla/; echo "Copied to Valhalla's volume"; fi
