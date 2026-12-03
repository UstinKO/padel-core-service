#!/usr/bin/env bash
# Версии инструментов хоста, от которых зависят исполняемые проверки.
# JDK, Node, pnpm, браузерный userspace и контейнеры закреплены в workflow.
set -euo pipefail
export LC_ALL=C
{
  printf '%s\n' "${ImageOS:-ubuntu-24.04}"
  dpkg-query -W -f='${binary:Package}=${Version}\n' libc6 libstdc++6 gzip tar zstd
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
