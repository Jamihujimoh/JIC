#!/usr/bin/env bash
set -euo pipefail

# JIC VPS Deployment Bootstrap (Ubuntu 22.04/24.04)
if [ ! -f backend/.env ]; then
  echo "Missing backend/.env file. Copy backend/.env.example to backend/.env and fill in strong secrets first."
  exit 1
fi

echo "[JIC] Building and launching backend, PostgreSQL, Redis, coturn, and Nginx..."
docker compose --env-file backend/.env up -d --build
echo "[JIC] Checking backend health..."
sleep 5
curl -fsS http://127.0.0.1:8080/health || echo "Backend health check pending—verify logs with: docker compose logs -f backend"
