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
tar -cf target/ci-build/classes.tar "${classes[@]}"
tar -cf target/ci-build/jar.tar "$boot"
tar -cf target/ci-build/web.tar target/generated-resources/frontend
cd target/ci-build
sha256sum classes.tar jar.tar web.tar | python3 -c '
import json, sys
pairs = (line.split() for line in sys.stdin)
print("hashes=" + json.dumps({name.removesuffix(".tar"): digest for digest, name in pairs}))
' >> "$GITHUB_OUTPUT"
