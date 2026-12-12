#!/usr/bin/env bash
# Checks the native libraries inside an APK:
#   * libndkqsp.so (QSP 5.9.5) and libndkqsplegacy.so (QSP 5.7.0) are present for every
#     supported ABI,
#   * every LOAD segment is aligned to at least 16 KB (Android 15+ 16 KB page size devices).
# Usage: verify-apk.sh path/to/app.apk
set -euo pipefail

apk="${1:?usage: verify-apk.sh <apk>}"
abis="armeabi-v7a arm64-v8a x86 x86_64"
min_align=$((0x4000))

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
unzip -q "$apk" 'lib/*' -d "$work"

echo "Native libraries in $(basename "$apk"):"
(cd "$work" && find lib -type f | sort)

status=0
for abi in $abis; do
  for lib in libndkqsp.so libndkqsplegacy.so; do
    so="$work/lib/$abi/$lib"
    if [ ! -f "$so" ]; then
      echo "FAIL  $abi: $lib is missing"
      status=1
      continue
    fi
    lowest=""
    while read -r align; do
      value=$((align))
      if [ -z "$lowest" ] || [ "$value" -lt "$lowest" ]; then lowest="$value"; fi
    done < <(readelf -lW "$so" | awk '$1 == "LOAD" { print $NF }')
    if [ -z "$lowest" ]; then
      echo "FAIL  $abi/$lib: no LOAD segments found"
      status=1
    elif [ "$lowest" -ge "$min_align" ]; then
      echo "OK    $abi/$lib: lowest LOAD alignment $lowest bytes"
    else
      echo "FAIL  $abi/$lib: lowest LOAD alignment $lowest bytes (need >= $min_align)"
      status=1
    fi
  done
done
exit "$status"
