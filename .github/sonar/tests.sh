#!/usr/bin/env bash
# Only instrument test JVMs. No agent or test classes enter the mod.
set -euo pipefail
dir=build/sonar
suite() {
  local mc=$1 out="$dir/$1" resources="build/ported/$1/resources"
  local name file failed=0
  local -a agents
  if [[ -d mc$mc ]]; then resources="mc$mc/$resources"; fi
  for file in "$out"/test/io/github/hiveko/atmospheretweaks/Test*.class; do
    name=$(basename "$file" .class)
    case "$name" in *'$'*|TestResources|TestWorld) continue ;; esac
    if [[ $name == TestWater || $name == TestEndVeil || $name == TestDust ]]; then
      if java -da -cp "$(cat "$out/runtime")" "io.github.hiveko.atmospheretweaks.$name" "$resources" \
          >"$out/$name.disabled.log" 2>&1 || ! grep -Fq "AssertionError: Run $name with -ea" "$out/$name.disabled.log"; then
        echo "::error::$mc $name did not reject disabled assertions as expected"
        failed=1
      else
        echo "Verified assertion guard $mc $name"
      fi
    fi
    agents=()
    if [[ $name == TestClient || $name == TestSkyPass ]]; then
      agents+=("-javaagent:$(cat "$out/mockito")")
    fi
    echo "Testing $mc $name"
    if ! java -ea -Xmx2g --enable-native-access=ALL-UNNAMED "${agents[@]}" \
      "-javaagent:$dir/agent.jar=destfile=$out/tests.exec,includes=io.github.hiveko.atmospheretweaks.*" \
      -cp "$(cat "$out/runtime")" "io.github.hiveko.atmospheretweaks.$name" "$resources" \
      >"$out/$name.log" 2>&1; then
      echo "::error::$mc $name failed"
      tail -n 25 "$out/$name.log"
      failed=1
    fi
  done
  java -jar "$dir/cli.jar" report "$out/tests.exec" --classfiles "$out/main" --xml "$out/jacoco.xml" || return 1
  return "$failed"
}

if [[ $# == 1 ]]; then
  suite "$1"
  exit
fi

for jar in agent cli; do
  classifier=nodeps
  if [[ $jar == agent ]]; then classifier=runtime; fi
  curl --proto '=https' --proto-redir '=https' -fsSL --retry 3 "https://repo.maven.apache.org/maven2/org/jacoco/org.jacoco.$jar/0.8.14/org.jacoco.$jar-0.8.14-$classifier.jar" -o "$dir/$jar.jar"
done
sha256sum -c <<'CHECKSUMS'
3fb76eea65f81bd9415202bab34b6571728841dff1ab8e6bbe81adc2e299face  build/sonar/agent.jar
811c7f8c6b358c5d68a8973cfa867f6892be7a671b697a4b13c4b447e6daf75c  build/sonar/cli.jar
CHECKSUMS

export LIBGL_ALWAYS_SOFTWARE=1
for spec in versions/*.properties; do basename "$spec" .properties; done |
  xargs -P 3 -n 1 xvfb-run -a bash "$0"
