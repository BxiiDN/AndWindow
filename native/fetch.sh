#!/usr/bin/env bash
# Download and verify every source in versions.env into $DL (default native/work/dl).
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); . "$here/versions.env"
DL=${DL:-$here/work/dl}; mkdir -p "$DL"
for line in $SOURCES; do
  IFS='|' read -r file url sha <<<"$line"
  if ! echo "$sha  $DL/$file" | sha256sum -c --status 2>/dev/null; then
    echo "fetch $file"
    curl -fsSL --retry 5 -o "$DL/$file.part" "$url"
    echo "$sha  $DL/$file.part" | sha256sum -c --status || { echo "SHA-256 mismatch: $file" >&2; exit 1; }
    mv "$DL/$file.part" "$DL/$file"
  fi
done
