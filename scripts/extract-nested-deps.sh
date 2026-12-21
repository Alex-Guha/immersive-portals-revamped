#!/usr/bin/env bash
# Several mods on the compile classpath ship their classes / libraries as jar-in-jar
# (Sodium 0.8.x, Iris, Sable, Create, Create Aeronautics, Pym ...; LambDynamicLights in Fabric's META-INF/jars). Gradle only sees the outer
# wrapper jar, so extract the nested jars (recursively) into deps/ (gitignored), where
# build.gradle picks them up as compileOnly.
# Only the pinned versions: the jars `./gradlew downloadModJars` lists in build/ipa/mod-jars.txt, not every version in
# Gradle's cache. Jars this script extracted before and no longer extracts (an older pin's) are removed from deps/;
# deps/.nested-jars lists what it extracted.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p deps
LIST=build/ipa/mod-jars.txt
PROJECTS=" sodium iris sable create create-aeronautics distanthorizons sable-ragdolls pym "
# Their jar-in-jar under META-INF/jars, Fabric's layout, instead (only these: other mods bundle Fabric API there)
FABRIC_LAYOUT=" lambdynamiclights "
JAR=${JAVA_HOME:+$JAVA_HOME/bin/}jar
if [ ! -f "$LIST" ] || [ build.gradle -nt "$LIST" ]; then
  echo "$LIST is missing or older than build.gradle: run ./gradlew downloadModJars first" >&2
  exit 1
fi

extracted=()
extract_nested() {  # $1 = jar to inspect, $2 = its nested jars' folder (default META-INF/jarjar)
  local tmp dir=${2:-META-INF/jarjar}; tmp=$(mktemp -d)
  # the JDK's jar tool (needed for the build anyway): unzip is not on every machine
  (cd "$tmp" && "$JAR" xf "$1" "$dir")
  for inner in "$tmp/$dir"/*.jar; do
    [ -f "$inner" ] || continue
    cp "$inner" "deps/$(basename "$inner")"
    extracted+=("$(basename "$inner")")
    echo "extracted $(basename "$inner")"
    extract_nested "$inner" "$dir"
  done
  rm -rf "$tmp"
}

# Gradle's cache keeps each jar under .../maven.modrinth/<project>/<version>/<hash>/
while read -r outer; do
  project=$(echo "$outer" | sed -nE 's#.*/maven\.modrinth/([^/]+)/[^/]+/[^/]+/[^/]+$#\1#p')
  case "$PROJECTS" in *" $project "*) extract_nested "$outer" ;; esac
  case "$FABRIC_LAYOUT" in *" $project "*) extract_nested "$outer" META-INF/jars ;; esac
done < "$LIST"

# Drop what an earlier run extracted and this one did not (an older pin's), before the duplicates below, which
# would otherwise keep the higher of an old and a new version
if [ -f deps/.nested-jars ]; then
  while read -r name; do
    case " ${extracted[*]} " in *" $name "*) ;; *) [ -f "deps/$name" ] && rm -f "deps/$name" && echo "removed stale $name" ;; esac
  done < deps/.nested-jars
fi

# Drop older duplicates of the same library (e.g. fabric-renderer-api bundled by both Sodium and Iris)
for prefix in $(ls deps | sed -E 's/-[0-9][^/]*\.jar$//' | sort | uniq -d); do
  for old in $(ls deps/"$prefix"-[0-9]*.jar | sort -V | head -n -1); do
    rm -f "$old"; echo "removed duplicate $(basename "$old")"
  done
done
printf '%s\n' "${extracted[@]}" | sort -u > deps/.nested-jars
