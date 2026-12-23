#!/bin/bash
# pack.sh — build a signed NexPlayer .nx module WITHOUT Gradle/network.
#
#   plugin/pack.sh <module-dir> [--out file.nx] [--key private.pem]
#                  [--pub public.der] [--api api.jar] [--android-jar path]
#                  [--v2]
#
# Module dir layout:
#   manifest.json            (id/name/version/versionCode/contract/entry/...)
#   src/main/java/**/*.java  (or java/**/*.java — legacy modules-src layout)
#   icon.png  banner.png     (optional, module root or assets/)
#   assets/<name>            (optional signed assets, e.g. theme wallpaper;
#                             bare names must match [a-z0-9][a-z0-9._-]{0,63})
#
# Signing: SHA256withRSA over manifest.json + classes.dex + icon.png? +
# banner.png? + assets in sorted bare-name order — exactly what the host
# NxPackage verifier checks. --v2 (or "signing": 2 in manifest.json) also
# writes signature-v2.bin, which signs every entry's name, length and
# SHA-256; hosts older than the v2 verifier refuse such packages. With no
# --key, a DEV key is generated once in
# <module-dir>/.dev-key/ (never ship/commit it; first install pins your
# author fingerprint, so releases must keep the same key).
#
# Compile classpath, in order: --api / $NEXMODULE_API_JAR, then a kit
# nexmodule-api jar if built, else the kit's contract sources
# (nexmodule-api/src/.../modules/host, read-only — a fresh clone packs
# with no pre-build), else host contract sources ($NEX_HOST_CONTRACT_DIR).
# Contract classes are never dexed into the .nx;
# the host classloader supplies the shared NexModule/ModuleHost types.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
KIT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
MODULE_DIR="" OUT="" KEY="" PUB="" API_JAR="${NEXMODULE_API_JAR:-}" ANDROID_JAR_ARG="" V2=0
while [ $# -gt 0 ]; do
  case "$1" in
    --out) OUT="$2"; shift 2;;
    --key) KEY="$2"; shift 2;;
    --pub) PUB="$2"; shift 2;;
    --api) API_JAR="$2"; shift 2;;
    --android-jar) ANDROID_JAR_ARG="$2"; shift 2;;
    --v2) V2=1; shift;;
    -h|--help) sed -n '2,29p' "$0"; exit 0;;
    *) if [ -z "$MODULE_DIR" ]; then MODULE_DIR="$1"; else echo "unexpected arg: $1" >&2; exit 2; fi; shift;;
  esac
done
[ -n "$MODULE_DIR" ] || { echo "usage: pack.sh <module-dir> [--out file.nx] [--key private.pem]" >&2; exit 2; }
MODULE_DIR="$(cd "$MODULE_DIR" && pwd)"
[ -f "$MODULE_DIR/manifest.json" ] || { echo "no manifest.json in $MODULE_DIR" >&2; exit 1; }

# --- toolchain -------------------------------------------------------------
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -f "$MODULE_DIR/local.properties" ]; then
  SDK="$(sed -n 's/^sdk\.dir=//p' "$MODULE_DIR/local.properties" | head -1)"
fi
ANDROID_JAR="$ANDROID_JAR_ARG"
if [ -z "$ANDROID_JAR" ]; then
  for p in "$SDK"/platforms/android-3*/android.jar "$SDK"/platforms/android-*/android.jar; do
    [ -f "$p" ] && ANDROID_JAR="$p"   # last (highest) match wins
  done
fi
[ -n "$ANDROID_JAR" ] && [ -f "$ANDROID_JAR" ] || {
  echo "android.jar not found — set ANDROID_HOME or pass --android-jar" >&2; exit 1; }
D8=""
for d in "$SDK"/build-tools/*/d8; do [ -x "$d" ] && D8="$d"; done
[ -n "$D8" ] || { echo "d8 not found under $SDK/build-tools" >&2; exit 1; }
command -v javac >/dev/null || { echo "javac not on PATH (need JDK 17)" >&2; exit 1; }
command -v openssl >/dev/null && command -v zip >/dev/null || {
  echo "openssl and zip are required" >&2; exit 1; }

# --- manifest sanity (host re-validates; fail early with a clear name) -----
field() { sed -n "s/.*\"$1\"[[:space:]]*:[[:space:]]*\"\([^\"]*\)\".*/\1/p" "$MODULE_DIR/manifest.json" | head -1; }
MOD_ID="$(field id)"; MOD_VERSION="$(field version)"; MOD_ENTRY="$(field entry)"
[ -n "$MOD_ID" ] && [ -n "$MOD_VERSION" ] && [ -n "$MOD_ENTRY" ] || {
  echo "manifest.json needs id, version and entry" >&2; exit 1; }
if [ -z "$OUT" ]; then
  SHORT="${MOD_ID##*.}"
  OUT="$MODULE_DIR/build/$SHORT-$MOD_VERSION.nx"
fi
mkdir -p "$(dirname "$OUT")"
case "$OUT" in /*) ;; *) OUT="$(pwd)/$OUT";; esac

# --- sources + compile classpath -------------------------------------------
SRC_DIR=""
for c in "$MODULE_DIR/src/main/java" "$MODULE_DIR/java" "$MODULE_DIR/src"; do
  [ -d "$c" ] && { SRC_DIR="$c"; break; }
done
[ -n "$SRC_DIR" ] || { echo "no Java sources (src/main/java) in $MODULE_DIR" >&2; exit 1; }

if [ -z "$API_JAR" ]; then
  for j in "$KIT_DIR"/nexmodule-api/build/nexmodule-api.jar \
           "$KIT_DIR"/nexmodule-api/build/libs/*.jar "$KIT_DIR"/nexmodule-api/*.jar \
           "$KIT_DIR"/api/*.jar; do
    [ -f "$j" ] && { API_JAR="$j"; break; }
  done
fi
HOST_DIR="${NEX_HOST_CONTRACT_DIR:-$KIT_DIR/../nexplayer-test/app/src/main/java/neel/nex/player/modules/host}"

WORK="$(mktemp -d)"; trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/classes" "$WORK/dex" "$WORK/pkg"
mapfile -t SOURCES < <(find "$SRC_DIR" -name '*.java' | sort)
[ "${#SOURCES[@]}" -gt 0 ] || { echo "no .java files under $SRC_DIR" >&2; exit 1; }
if [ -n "$API_JAR" ] && [ -f "$API_JAR" ]; then
  echo "api: $API_JAR"
  javac -encoding UTF-8 -cp "$ANDROID_JAR:$API_JAR" -d "$WORK/classes" "${SOURCES[@]}"
elif [ -f "$KIT_DIR/nexmodule-api/src/main/java/neel/nex/player/modules/host/ModuleHost.java" ]; then
  API_SRC="$KIT_DIR/nexmodule-api/src/main/java/neel/nex/player/modules/host"
  echo "api: kit contract sources (read-only) $API_SRC"
  javac -encoding UTF-8 -cp "$ANDROID_JAR" -d "$WORK/classes" \
    "$API_SRC/ModuleHost.java" "$API_SRC"/NexModule*.java "${SOURCES[@]}"
elif [ -f "$HOST_DIR/ModuleHost.java" ] && [ -f "$HOST_DIR/NexModule.java" ]; then
  echo "api: host contract sources (read-only) $HOST_DIR"
  javac -encoding UTF-8 -cp "$ANDROID_JAR" -d "$WORK/classes" \
    "$HOST_DIR/ModuleHost.java" "$HOST_DIR"/NexModule*.java "${SOURCES[@]}"
else
  echo "no nexmodule-api jar/sources and no host contract at $HOST_DIR" >&2
  echo "set NEXMODULE_API_JAR or NEX_HOST_CONTRACT_DIR" >&2; exit 1
fi

# Dex ONLY module classes — never the shared host contract.
find "$WORK/classes" -name '*.class' \
  ! -path '*/neel/nex/player/modules/host/*' | sort > "$WORK/list.txt"
[ -s "$WORK/list.txt" ] || { echo "no module classes compiled" >&2; exit 1; }
D8_CP=(--classpath "$WORK/classes")
[ -n "$API_JAR" ] && [ -f "$API_JAR" ] && D8_CP+=(--classpath "$API_JAR")
"$D8" "${D8_CP[@]}" --lib "$ANDROID_JAR" --min-api 23 \
  --output "$WORK/dex" @"$WORK/list.txt"

# --- package ---------------------------------------------------------------
cp "$MODULE_DIR/manifest.json" "$WORK/pkg/manifest.json"
cp "$WORK/dex/classes.dex" "$WORK/pkg/classes.dex"
ENTRIES=(manifest.json classes.dex)
SIGN_FILES=("$WORK/pkg/manifest.json" "$WORK/pkg/classes.dex")
for art in icon.png banner.png; do
  if [ -f "$MODULE_DIR/$art" ]; then cp "$MODULE_DIR/$art" "$WORK/pkg/$art"
  elif [ -f "$MODULE_DIR/assets/$art" ]; then cp "$MODULE_DIR/assets/$art" "$WORK/pkg/$art"
  else continue; fi
  ENTRIES+=("$art"); SIGN_FILES+=("$WORK/pkg/$art")
done
if [ -d "$MODULE_DIR/assets" ]; then
  mkdir -p "$WORK/pkg/assets"
  while IFS= read -r f; do
    bare="$(basename "$f")"
    # icon/banner already shipped at package root (legacy layout)
    if { [ "$bare" = icon.png ] || [ "$bare" = banner.png ]; } \
       && [ ! -f "$MODULE_DIR/$bare" ]; then continue; fi
    case "$bare" in
      [a-z0-9]*) ;;
      *) echo "asset name must start [a-z0-9]: $bare" >&2; exit 1;;
    esac
    case "$bare" in
      *[!a-z0-9._-]*) echo "asset name invalid [a-z0-9._-]: $bare" >&2; exit 1;;
    esac
    cp "$f" "$WORK/pkg/assets/$bare"
    ENTRIES+=("assets/$bare"); SIGN_FILES+=("$WORK/pkg/assets/$bare")
  done < <(find "$MODULE_DIR/assets" -maxdepth 1 -type f | sort)
  rmdir "$WORK/pkg/assets" 2>/dev/null || true
fi

# --- signing key (dev key generated once if none supplied) -----------------
if [ -z "$KEY" ]; then
  KEY_DIR="$MODULE_DIR/.dev-key"; mkdir -p "$KEY_DIR"
  KEY="$KEY_DIR/dev-signing-private.pem"; PUB="$KEY_DIR/dev-signing-public.der"
  if [ ! -f "$KEY" ]; then
    echo "generating DEV signing key in $KEY_DIR (keep it; do not commit it)"
    openssl genrsa -out "$KEY" 2048 >/dev/null 2>&1
    chmod 600 "$KEY"
    openssl rsa -in "$KEY" -pubout -outform DER -out "$PUB" >/dev/null 2>&1
  fi
fi
[ -f "$KEY" ] || { echo "signing key not found: $KEY" >&2; exit 1; }
if [ -z "$PUB" ]; then
  PUB="$WORK/publickey.der"
  openssl rsa -in "$KEY" -pubout -outform DER -out "$PUB" >/dev/null 2>&1
fi
cp "$PUB" "$WORK/pkg/publickey.der"
cat "${SIGN_FILES[@]}" | openssl dgst -sha256 -sign "$KEY" > "$WORK/pkg/signature.bin"
ENTRIES+=(publickey.der)

# --- signature v2: "NXSIG2\n" + "name length sha256" per entry, sorted ----
if grep -Eq '"signing"[[:space:]]*:[[:space:]]*2' "$WORK/pkg/manifest.json"; then V2=1; fi
if [ "$V2" = 1 ]; then
  {
    printf 'NXSIG2\n'
    printf '%s\n' "${ENTRIES[@]}" | LC_ALL=C sort | while IFS= read -r e; do
      printf '%s %s %s\n' "$e" "$(wc -c < "$WORK/pkg/$e" | tr -d ' ')" \
        "$(sha256sum "$WORK/pkg/$e" | cut -d' ' -f1)"
    done
  } > "$WORK/v2.txt"
  openssl dgst -sha256 -sign "$KEY" -out "$WORK/pkg/signature-v2.bin" "$WORK/v2.txt"
  ENTRIES+=(signature-v2.bin)
fi
ENTRIES+=(signature.bin)

rm -f "$OUT"
(cd "$WORK/pkg" && zip -q -X "$OUT" "${ENTRIES[@]}")
echo "packed: $OUT"
ls -l "$OUT"; sha256sum "$OUT"; unzip -l "$OUT"
