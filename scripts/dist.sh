#!/bin/bash
# Builds the release jars of every node from this checkout into dist/ (gitignored) with clear names,
# and writes dist/README.txt (which file goes with which Minecraft version and loader, sizes, SHA-256).
#
#   scripts/dist.sh            # core tests, every modern node, 1.8.9 & 1.7.10 legacy jars
#   scripts/dist.sh --no-build # only collect jars that were already built
#
# Needs JDK 25 (JAVA_HOME, or auto-detected JDK 25) for the modern build and a JDK 8
# for 1.8.9 (PACKS_JDK8_HOME, else the Eclipse Adoptium jdk-8* folder). Machine rules: 4 workers,
# the 2 GB heaps from gradle.properties, no daemon left behind by the legacy build.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$(pwd)
VERSION=$(grep '^mod.version=' gradle.properties | cut -d= -f2)

if [ "${1:-}" != "--no-build" ]; then
  if [ -z "${JAVA_HOME:-}" ]; then
    for cand in \
      "/c/Program Files/Eclipse Adoptium/"jdk-25* \
      "/c/Program Files/Java/"jdk-25* \
      /c/Users/*/.jdks/*25* \
      "/usr/lib/jvm/"java-25* \
      "${HOME:-}"/.jdks/*25*; do
      if [ -x "$cand/bin/java" ] || [ -x "$cand/bin/java.exe" ]; then
        export JAVA_HOME="$cand"
        break
      fi
    done
    if [ -z "${JAVA_HOME:-}" ]; then echo "no JDK 25 found: set JAVA_HOME" >&2; exit 1; fi
  fi
  # No build cache: release jars and the test run come from this checkout's sources alone.
  ./gradlew clean :checkCompatBoundary :core:checkNoMinecraft :core:test assemble :forge-1.7.10:checkSrgNames --no-build-cache --max-workers=4
  JDK8="${PACKS_JDK8_HOME:-}"
  if [ -z "$JDK8" ]; then JDK8=$(ls -d "/c/Program Files/Eclipse Adoptium/"jdk-8* 2>/dev/null | head -1 || true); fi
  if [ -z "$JDK8" ]; then echo "no JDK 8 found: set PACKS_JDK8_HOME" >&2; exit 1; fi
  case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*)
      # Git Bash on Windows: the batch wrapper by its full path (it reads PACKS_JDK8_HOME as a
      # Windows path), with the project dir given explicitly.
      legacy_win=$(cygpath -w "$ROOT/legacy/forge-1.8.9")
      PACKS_JDK8_HOME="$(cygpath -w "$JDK8")" cmd //c "$legacy_win\gradlew.bat" -p "$legacy_win" clean build --max-workers=4 ;;
    *)
      (cd legacy/forge-1.8.9 && JAVA_HOME="$JDK8" ./gradlew clean build --max-workers=4) ;;
  esac
fi

rm -rf dist
mkdir -p dist
README=dist/README.txt
{
  echo "Packs $VERSION release jars"
  echo
  echo "Pick the ONE file for your Minecraft version and loader and put it in the mods folder of"
  echo "that game profile. Each jar claims only the versions it was launched and tested on (the"
  echo "Minecraft column; a range like 1.21.9-1.21.10 means every version in it)."
  echo
  printf '%-36s %-15s %-9s %-6s %s\n' "File" "Minecraft" "Loader" "Java" "Also needs"
} > "$README"

row() {
  # row <file> <minecraft> <loader> <java> <also needs>
  printf '%-36s %-15s %-9s %-6s %s\n' "$1" "$2" "$3" "$4" "$5" >> "$README"
}

for dir in mod/versions/*/; do
  node=$(basename "$dir")
  if [[ "$node" == *-neoforge ]]; then
    mc=${node%-neoforge}
    loader=neoforge
    src=$(ls "$dir"build/libs/packs-neoforge-"$VERSION"+"$mc".jar 2>/dev/null || true)
    neo=$(grep '^deps.neoforge=' "$dir"gradle.properties | cut -d= -f2)
    needs="NeoForge $neo or newer for $mc"
  else
    mc=$node
    loader=fabric
    src=$(ls "$dir"build/libs/packs-fabric-"$VERSION"+"$mc".jar 2>/dev/null || true)
    api=$(grep '^deps.fabric_api=' "$dir"gradle.properties | cut -d= -f2)
    needs="Fabric Loader 0.20.1+, Fabric API (built with $api)"
  fi
  if [ -z "$src" ]; then echo "missing jar for $node" >&2; exit 1; fi
  case "$mc" in 26.*) java=25 ;; *) java=21 ;; esac
  name="packs-$VERSION+$loader-$mc.jar"
  cp "$src" "dist/$name"
  # The versions the jar claims (mod.mc_range: Fabric ">=1.21.9 <=1.21.10", "~26.3" or "1.21.11",
  # NeoForge "[1.21.11]"), shown as "1.21.9-1.21.10".
  range=$(grep '^mod.mc_range=' "$dir"gradle.properties | cut -d= -f2-)
  claims=$(echo "$range" | sed -E 's/^>=([^ ]+) <=([^ ]+)$/\1-\2/; s/^\[([^],]+),([^]]+)\]$/\1-\2/; s/^\[([^]]+)\]$/\1/; s/^~//')
  row "$name" "${claims:-$mc}" "$loader" "$java" "$needs"
done

legacy=legacy/forge-1.8.9/build/dist/packs-forge-"$VERSION"+1.8.9.jar
if [ ! -f "$legacy" ]; then echo "missing $legacy (build it with legacy/forge-1.8.9: clean build)" >&2; exit 1; fi
cp "$legacy" "dist/packs-$VERSION+forge-1.8.9.jar"
row "packs-$VERSION+forge-1.8.9.jar" "1.8.9" "forge" "8" "Forge 11.15.1.2318 (1.8.9). Not for Lunar or Badlion."

ornithe=legacy/ornithe-1.8.9/build/libs/packs-"$VERSION"+ornithe-1.8.9.jar
if [ ! -f "$ornithe" ]; then echo "missing $ornithe (build it with ./gradlew :ornithe-1.8.9:clean :ornithe-1.8.9:build)" >&2; exit 1; fi
cp "$ornithe" "dist/packs-$VERSION+ornithe-1.8.9.jar"
row "packs-$VERSION+ornithe-1.8.9.jar" "1.8.9" "ornithe" "8+" "Fabric Loader 0.16+, Ornithe Standard Libraries (OSL). Tested on OneClient 1.8.9."

forge17=legacy/forge-1.7.10/build/libs/packs-"$VERSION"+forge-1.7.10.jar
if [ ! -f "$forge17" ]; then echo "missing $forge17 (build it with ./gradlew :forge-1.7.10:build)" >&2; exit 1; fi
cp "$forge17" "dist/packs-$VERSION+forge-1.7.10.jar"
row "packs-$VERSION+forge-1.7.10.jar" "1.7.10" "forge" "8" "Forge 10.13.4.1614 (1.7.10)."

{
  echo
  echo "Not listed, not claimed: 1.21.2, 1.21.3, 1.20.x."
  echo
  echo "Sizes and SHA-256:"
  for f in dist/*.jar; do
    size=$(wc -c < "$f" | tr -d ' ')
    sum=$(sha256sum "$f" | cut -d' ' -f1)
    printf '%-36s %8s B  %s\n' "$(basename "$f")" "$size" "$sum"
  done
  echo
  echo "Built from commit $(git rev-parse --short HEAD) on $(date -u +%Y-%m-%d)."
  echo "Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft."
} >> "$README"

echo "dist/ ready:"
cat "$README"
