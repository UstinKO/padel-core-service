#!/usr/bin/env bash
# Версии инструментов хоста, от которых зависят исполняемые проверки.
# JDK, Node, pnpm, браузерный userspace и контейнеры закреплены в workflow.
set -euo pipefail
export LC_ALL=C
# При неизвестной версии образа проверки выполняются, но их результат не переиспользуется.
if [[ -z "${ImageOS:-}" || -z "${ImageVersion:-}" ]]; then
  echo 'image='
  exit 0
fi
{
  printf '%s\n' "$ImageOS" "$ImageVersion"
  cat /etc/os-release
  uname -m
  git --version
  python3 --version
  bash --version | sed -n '1p'
  mvn --version | sed -n '1p'
  docker version --format '{{.Server.Version}}'
  docker compose version --short
  openssl version
} | sha256sum | awk '{print "image=" $1}'
