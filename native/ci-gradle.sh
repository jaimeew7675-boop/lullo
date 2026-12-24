#!/usr/bin/env bash
# Runs Gradle for CI. When Maven Central or the plugin portal refuses or drops a download, it waits and tries again
# (at most 4 times). Any other failure, a failed test above all, ends the job at once.
set -uo pipefail
cd "$(dirname "$0")"; log=$(mktemp)
for n in 1 2 3 4; do
  ./gradlew "$@" --console=plain 2>&1 | tee "$log" | grep -vE "^$|^> Task|Downloading"; s=${PIPESTATUS[0]}
  [ "$s" = 0 ] && exit 0
  grep -qE "Could not (GET|HEAD|download)|could not resolve plugin artifact" "$log" || exit "$s"
  # Gradle says "not found" for a refusal (429) too, so ask the servers and show what they answer
  echo "a download failed, try $n"
  v=$(sed -n 's/^kotlin *= *"\(.*\)"/\1/p' gradle/libs.versions.toml); m=org.jetbrains.kotlin.multiplatform
  for u in https://repo.maven.apache.org/maven2 https://plugins.gradle.org/m2; do
    echo "  $u answers $(curl -sS -o /dev/null -L -m 20 -w '%{http_code} %header{retry-after}' "$u/${m//.//}/$m.gradle.plugin/$v/$m.gradle.plugin-$v.pom" 2>&1)"; done
  [ $n = 4 ] || sleep $((n * 45))
done
exit "$s"
