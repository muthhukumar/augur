#!/usr/bin/env bash
# Launcher icon guard: fail while the app still ships android-app-template's placeholder mark.
#
# Every app copied from this template starts with the same placeholder launcher icon — one grey
# circle, `drawable/ic_launcher_foreground.xml` + `drawable/ic_launcher_monochrome.xml`. Agents
# rename the package, build, install and ship without ever drawing the app's own mark, so the phone
# shows a generic circle. This script is the deterministic gate: `app/build.gradle.kts` runs it from
# `preBuild`, so `make install`, `make apk`, `make release`, `./gradlew …` and the CI release fail
# until the icon is the app's own.
#
# It fails when the launcher icon, resolved from the manifest through the adaptive-icon layers, is
# one of the template's placeholder files, carries the template's marker comment, still draws the
# template circle, declares no icon, or uses the framework's default icon. An app whose icon was
# already replaced passes — nothing to configure.
#
# The template repo itself is exempt: its applicationId is still com.example.app. Run
# `scripts/rename.sh` on a copy and the guard switches on.
#
# Usage: scripts/check-launcher-icon.sh [--res DIR] [--manifest FILE] [--application-id ID] [--quiet]
# Exit: 0 the icon is the app's own, 1 still the template placeholder (or no icon), 2 usage/IO error.

set -euo pipefail

# The placeholder as shipped in the template. Detection is deliberately redundant: the exact files
# (sha256), the marker comment agents may edit around, and the pathData of the circle itself.
PLACEHOLDER_MARKER='Placeholder launcher mark'
PLACEHOLDER_PATH='M54,34m-17,0a17,17 0,1 1,34 0a17,17 0,1 1,-34 0'
PLACEHOLDER_SUMS='efad1113b68318d6f30389836b959312dfae21aca34d5288a410245d5b6b6324 f1323ce1f43b3f6f36a085caf3d531e40f1f568eef11a921e82644d728af530e'
TEMPLATE_APPLICATION_ID='com.example.app'

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
REPO_ROOT=$(cd "$SCRIPT_DIR/.." && pwd)

RES_DIR=''
MANIFEST=''
APPLICATION_ID=''
QUIET=0

usage() {
  cat <<'EOF'
usage: scripts/check-launcher-icon.sh [options]

Fails when the launcher icon is still android-app-template's placeholder (a grey circle).

  --res DIR              res/ directory of the app module (default: app/src/main/res)
  --manifest FILE        AndroidManifest.xml (default: <res>/../AndroidManifest.xml)
  --application-id ID    applicationId (default: read from <module>/build.gradle.kts)
  --quiet                print nothing when the icon is fine
  -h, --help             this message
EOF
}

die_usage() {
  printf 'check-launcher-icon: %s\n' "$1" >&2
  exit 2
}

while [ $# -gt 0 ]; do
  case "$1" in
    --res) [ $# -ge 2 ] || die_usage "--res needs a directory"; RES_DIR="$2"; shift 2 ;;
    --manifest) [ $# -ge 2 ] || die_usage "--manifest needs a file"; MANIFEST="$2"; shift 2 ;;
    --application-id) [ $# -ge 2 ] || die_usage "--application-id needs a value"; APPLICATION_ID="$2"; shift 2 ;;
    --quiet) QUIET=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) die_usage "unknown argument: $1" ;;
  esac
done

# Default to the two layouts the template produces: app/ at the repo root, or android/app/.
if [ -z "$RES_DIR" ]; then
  for candidate in "$PWD/app/src/main/res" "$PWD/android/app/src/main/res" \
    "$REPO_ROOT/app/src/main/res" "$REPO_ROOT/android/app/src/main/res"; do
    if [ -d "$candidate" ]; then RES_DIR="$candidate"; break; fi
  done
fi
[ -n "$RES_DIR" ] || die_usage "no app/src/main/res under $PWD or $REPO_ROOT (pass --res)"
[ -d "$RES_DIR" ] || die_usage "res directory not found: $RES_DIR"
RES_DIR=$(cd "$RES_DIR" && pwd)
MODULE_DIR=$(cd "$RES_DIR/../../.." && pwd) # res/ → main/ → src/ → the module (app/)
GRADLE_ROOT=$(cd "$MODULE_DIR/.." && pwd)

if [ -z "$MANIFEST" ]; then MANIFEST="$MODULE_DIR/src/main/AndroidManifest.xml"; fi
[ -f "$MANIFEST" ] || die_usage "manifest not found: $MANIFEST"

rel() { printf '%s' "${1#"$GRADLE_ROOT"/}"; }

# applicationId keeps the template repo harmless while its placeholder is still in place.
if [ -z "$APPLICATION_ID" ]; then
  for build_file in "$MODULE_DIR/build.gradle.kts" "$MODULE_DIR/build.gradle"; do
    [ -f "$build_file" ] || continue
    APPLICATION_ID=$(grep -oE 'applicationId[[:space:]]*=[[:space:]]*"[^"]+"' "$build_file" 2>/dev/null |
      head -1 | sed -E 's/.*"([^"]+)"/\1/') || true
    [ -n "$APPLICATION_ID" ] && break
  done
fi

if [ "$APPLICATION_ID" = "$TEMPLATE_APPLICATION_ID" ]; then
  [ "$QUIET" -eq 1 ] || printf 'launcher icon: template repo (applicationId %s), placeholder allowed\n' "$APPLICATION_ID"
  exit 0
fi

sha256_of() {
  if command -v shasum >/dev/null 2>&1; then
    shasum -a 256 "$1" | cut -d' ' -f1
  elif command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | cut -d' ' -f1
  else
    return 1
  fi
}

# Where the placeholder shows up inside a file: the marker comment, the circle, or the exact file.
placeholder_reason() {
  local file=$1 reason=''
  case "$file" in
    *.xml)
      if grep -qF "$PLACEHOLDER_MARKER" "$file"; then
        reason="$PLACEHOLDER_MARKER"
      elif grep -qF "$PLACEHOLDER_PATH" "$file"; then
        reason="template circle (pathData M54,34…)"
      fi
      ;;
  esac
  if [ -z "$reason" ]; then
    local sum
    sum=$(sha256_of "$file") || return 1
    case " $PLACEHOLDER_SUMS " in
      *" $sum "*) reason='byte-identical to the template placeholder' ;;
    esac
  fi
  [ -n "$reason" ] || return 1
  # Report the line where the evidence is, so the fix is one jump away.
  local line=1
  if [ "${file##*.}" = 'xml' ]; then
    line=$(grep -n -e "$PLACEHOLDER_MARKER" -e "$PLACEHOLDER_PATH" "$file" 2>/dev/null | head -1 | cut -d: -f1) || line=''
    [ -n "$line" ] || line=1
  fi
  printf '%s:%s: %s' "$(rel "$file")" "$line" "$reason"
  return 0
}

# @drawable/name or @mipmap/name → the files that resource could be, in any density.
resolve_resource() {
  local name=$1 type=$2 dir file
  for dir in "$RES_DIR/$type" "$RES_DIR/$type"-*; do
    [ -d "$dir" ] || continue
    for file in "$dir/$name.xml" "$dir/$name.png" "$dir/$name.webp"; do
      [ -f "$file" ] && printf '%s\n' "$file"
    done
  done
  return 0
}

manifest_icon=$(grep -oE 'android:icon[[:space:]]*=[[:space:]]*"[^"]+"' "$MANIFEST" 2>/dev/null |
  head -1 | sed -E 's/.*"([^"]+)"/\1/') || true

fail() {
  printf '\nlauncher icon: %s\n\n' "$1" >&2
  shift
  for line in "$@"; do printf '  %s\n' "$line" >&2; done
  cat >&2 <<EOF

The app must ship its own mark, not android-app-template's placeholder circle.
  1. Design the mark — design-language: ~/kit/design-language (or the app's own design/).
  2. Export it as res/drawable/ic_launcher_foreground.xml: 108dp viewport, artwork inside the
     66dp safe zone, and res/drawable/ic_launcher_monochrome.xml (single colour) for Android 13+
     themed icons. Keep res/mipmap-anydpi-v26/ic_launcher.xml pointing at both layers.
  3. Set the icon background colour (values/ic_launcher_background.xml or a colour your theme owns).

preBuild runs this check, so make install / make apk / make release / CI all fail until it passes.
EOF
  exit 1
}

if [ -z "$manifest_icon" ]; then
  fail "AndroidManifest.xml declares no android:icon" "$(rel "$MANIFEST"): no android:icon=\"…\""
fi

case "$manifest_icon" in
  @android:*)
    fail "the app uses the framework's default icon, not a mark of its own" \
      "$(rel "$MANIFEST"): android:icon=\"$manifest_icon\""
    ;;
  @drawable/*|@mipmap/*)
    ;;
  *)
    fail "android:icon=\"$manifest_icon\" is not a @drawable/ or @mipmap/ reference" \
      "$(rel "$MANIFEST"): android:icon=\"$manifest_icon\""
    ;;
esac

icon_type=${manifest_icon#@}
icon_type=${icon_type%%/*}
icon_name=${manifest_icon##*/}

icon_files=()
while IFS= read -r file; do
  [ -n "$file" ] && icon_files+=("$file")
done < <(resolve_resource "$icon_name" "$icon_type")

if [ ${#icon_files[@]} -eq 0 ]; then
  fail "android:icon points at $manifest_icon, which is not in res/" \
    "$(rel "$MANIFEST"): android:icon=\"$manifest_icon\"" \
    "looked in $(rel "$RES_DIR")/$icon_type*/$icon_name.{xml,png,webp}"
fi

# Follow the adaptive icon (and any nested <inset>) to the drawables actually drawn, then the
# background colour is free to stay the template's — only the mark has to be new.
chain=()
queue=("${icon_files[@]}")
seen=' '
while [ ${#queue[@]} -gt 0 ]; do
  file=${queue[0]}
  queue=("${queue[@]:1}")
  case "$seen" in *" $file "*) continue ;; esac
  seen="$seen$file "
  chain+=("$file")
  case "$file" in
    *.xml)
      while IFS= read -r ref; do
        [ -n "$ref" ] || continue
        ref_type=${ref%%/*}
        ref_name=${ref##*/}
        while IFS= read -r target; do
          [ -n "$target" ] || continue
          case "$seen" in *" $target "*) ;; *) queue+=("$target") ;; esac
        done < <(resolve_resource "$ref_name" "$ref_type")
      done < <(grep -oE '@(drawable|mipmap)/[A-Za-z0-9_.]+' "$file" 2>/dev/null |
        sed -E 's/^@//' | sort -u)
      ;;
  esac
done

placeholder_hits=()
has_mark=0
for file in "${chain[@]}"; do
  if reason=$(placeholder_reason "$file"); then
    placeholder_hits+=("$reason")
  else
    # The drawn layer, not the adaptive-icon container: a drawable or a real bitmap.
    case "$file" in
      */drawable*/*|*.png|*.webp) has_mark=1 ;;
    esac
  fi
done

if [ ${#placeholder_hits[@]} -gt 0 ]; then
  fail "still the template placeholder" \
    "${placeholder_hits[@]}" \
    "" \
    "applicationId ${APPLICATION_ID:-<unknown>}   ($(rel "$RES_DIR"))"
fi

if [ "$has_mark" -eq 0 ]; then
  fail "the adaptive icon draws no foreground layer" \
    "$(rel "$MANIFEST"): android:icon=\"$manifest_icon\"" \
    "" \
    "Add res/drawable/ic_launcher_foreground.xml and reference it from <foreground>."
fi

[ "$QUIET" -eq 1 ] || printf 'launcher icon: ok (%s, %s)\n' "${APPLICATION_ID:-applicationId unknown}" "$(rel "$RES_DIR")"
exit 0
