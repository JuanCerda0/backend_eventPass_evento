#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
test -f .env || { echo 'Falta .env en el manager' >&2; exit 1; }
while IFS='=' read -r key value || [ -n "$key" ]; do
  key=$(printf '%s' "$key" | tr -d '\r')
  case "$key" in ''|'#'*) continue ;; esac
  value=$(printf '%s' "$value" | tr -d '\r')
  export "$key=$value"
done < .env
export EVENTOS_IMAGE="${1:?Uso: deploy-swarm.sh <imagen ECR:SHA>}"
docker stack deploy --with-registry-auth -c stack.swarm.yaml eventpass-eventos
