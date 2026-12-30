#!/bin/sh
# Starts the demo on macOS or Linux. Stop it with: docker compose -p cvp-demo down -v
set -eu
cd "$(dirname "$0")/../.."
docker compose -f deploy/local/docker-compose.yml -f deploy/demo/compose.yml up --build -d
echo "Open http://localhost:8090"
