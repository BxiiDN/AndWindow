#!/usr/bin/env bash
# Download and verify every source in versions.env into $DL (default native/work/dl).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); . "$here/versions.env"
DL=${DL:-$here/work/dl}; mkdir -p "$DL"
ok() { # ok <file> <sha256 | tar:sha256 of the unpacked tar>
  case $2 in
    tar:*) [ "$( (gzip -dc "$1" || bzip2 -dc "$1") 2>/dev/null | sha256sum | cut -d' ' -f1)" = "${2#tar:}" ];;
    *) echo "$2  $1" | sha256sum -c --status 2>/dev/null;;
  esac
}
for line in $SOURCES; do
  IFS='|' read -r file url sha <<<"$line"
  if ! ok "$DL/$file" "$sha"; then
    echo "fetch $file"
    curl -fsSL --retry 5 -o "$DL/$file.part" "$url"
    ok "$DL/$file.part" "$sha" || { echo "SHA-256 mismatch: $file" >&2; exit 1; }
    mv "$DL/$file.part" "$DL/$file"
  fi
done
