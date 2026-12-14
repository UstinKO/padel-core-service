#!/usr/bin/env bash
# Один результат чистой сборки для Maven, браузеров и изолированных preview.
set -euo pipefail
mkdir -p target/ci-build
shopt -s nullglob
classes=(padel-*/target/classes padel-*/target/test-classes)
libraries=(padel-*/target/*.jar)
boot=padel-bootstrap/target/padel-core-service-0.0.1-SNAPSHOT.jar
for jar in "${libraries[@]}"; do
  [[ "$jar" == "$boot" ]] || classes+=("$jar")
done
test -s "$boot"
test -s target/generated-resources/frontend/static/web/index.html
test -d padel-bootstrap/target/test-classes
# Отдельный вызов surefire:test использует установленные Maven-артефакты библиотек.
repo="${CI_MAVEN_REPOSITORY:-$HOME/.m2/repository}/com/padle/core"
for library in "${libraries[@]}"; do
  [[ "$library" == "$boot" ]] && continue
  module=${library%%/*}
  name=${library##*/}
  version=${name#"$module"-}
  version=${version%.jar}
  dest="target/ci-reactor/com/padle/core/$module/$version"
  mkdir -p "$dest"
  cp "$repo/$module/$version/$name" "$repo/$module/$version/$module-$version.pom" "$dest/"
done
dest="target/ci-reactor/com/padle/core/padel-parent/$version"
mkdir -p "$dest"
cp "$repo/padel-parent/$version/padel-parent-$version.pom" "$dest/"
# В браузерном контейнере нет системного Maven. Передаём тот же дистрибутив раннера.
maven_bin=$(realpath "$(command -v mvn)")
maven_home=$(dirname "$(dirname "$maven_bin")")
mkdir -p target/ci-maven/conf
cp -RL "$maven_home"/{bin,boot,lib,LICENSE,NOTICE} target/ci-maven/
cp -R "$maven_home/conf/logging" target/ci-maven/conf/
tar -cf target/ci-build/classes.tar "${classes[@]}" target/ci-reactor target/ci-maven
tar -cf target/ci-build/jar.tar "$boot"
tar -cf target/ci-build/web.tar target/generated-resources/frontend
cd target/ci-build
sha256sum classes.tar jar.tar web.tar | python3 -c '
import json, sys
pairs = (line.split() for line in sys.stdin)
print("hashes=" + json.dumps({name.removesuffix(".tar"): digest for digest, name in pairs}))
' >> "$GITHUB_OUTPUT"
