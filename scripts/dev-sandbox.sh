#!/usr/bin/env bash
# Local dev runner for environments without Docker (e.g. v0 / Vercel Sandbox).
# Starts a local Postgres 16 (+pgvector) and runs the Spring Boot backend on $PORT (default 8080).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PGDATA_DIR="${PGDATA_DIR:-/vercel/share/pgdata}"
PG_PORT="${PG_PORT:-5432}"

if [ -f "$ROOT/.env.development.local" ]; then
  set -a; . "$ROOT/.env.development.local"; set +a
fi

if [ ! -f "$PGDATA_DIR/PG_VERSION" ]; then
  initdb -D "$PGDATA_DIR" -U postgres --auth=trust -E UTF8 >/dev/null
fi
mkdir -p /tmp/pgsock
if ! pg_ctl -D "$PGDATA_DIR" status >/dev/null 2>&1; then
  pg_ctl -D "$PGDATA_DIR" -o "-p $PG_PORT -k /tmp/pgsock -c listen_addresses=localhost" -l /tmp/pg.log -w start
fi
psql -h localhost -p "$PG_PORT" -U postgres -tc "select 1 from pg_database where datname='invoice_db'" | grep -q 1 \
  || psql -h localhost -p "$PG_PORT" -U postgres -c "create database invoice_db"

export DATABASE_URL="${DATABASE_URL:-jdbc:postgresql://localhost:$PG_PORT/invoice_db}"
export DATABASE_USERNAME="${DATABASE_USERNAME:-postgres}"
export OCR_ENGINE="${OCR_ENGINE:-tesseract}"
export TESSDATA_PREFIX="${TESSDATA_PREFIX:-/usr/share/tesseract/tessdata}"
if [ -z "${OPENROUTER_API_KEY:-}" ]; then
  echo "WARNING: OPENROUTER_API_KEY is not set; AI extraction will fail and fall back to rule-based parsing." >&2
  export OPENROUTER_API_KEY="unset"
fi

cd "$ROOT/backend"
exec mvn -q -B -DskipTests spring-boot:run
