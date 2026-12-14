#!/usr/bin/env bash
set -euo pipefail

if [ ! -f .env ]; then
  echo "ERROR: .env not found. Run: cp .env.prod.example .env and edit secrets first." >&2
  exit 1
fi

set -a
source .env
set +a

if [ "${POSTGRES_PASSWORD:-}" = "" ] || [ "${POSTGRES_PASSWORD}" = "replace_with_strong_32char_password" ] || [ "${POSTGRES_PASSWORD}" = "cpq_dev_change_me" ]; then
  echo "ERROR: Set a strong non-default POSTGRES_PASSWORD in .env before deploying." >&2
  exit 1
fi

if ! docker network inspect edge_proxy >/dev/null 2>&1; then
  echo "Creating shared Docker network edge_proxy..."
  docker network create edge_proxy
fi

docker compose -f docker-compose.yml -f docker-compose.prod.yml up -d --build

echo "Waiting for internal API container health..."
for _ in $(seq 1 30); do
  if docker compose -f docker-compose.yml -f docker-compose.prod.yml exec -T api \
      wget -qO- http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"'; then
    echo "CPQ stack is healthy and attached to edge_proxy as cpq-web:80."
    exit 0
  fi
  sleep 2
done

echo "ERROR: CPQ API did not become healthy in time." >&2
exit 1
