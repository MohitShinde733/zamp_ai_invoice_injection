#!/usr/bin/env bash
set -euo pipefail

export HOME=/home/user
export PGDATA="${PGDATA:-/home/user/data/pgdata}"
export PGHOST=127.0.0.1
export PGPORT=5432
export PGUSER="${DATABASE_USERNAME:-postgres}"
export PGPASSWORD="${DATABASE_PASSWORD:-postgres}"
export POSTGRES_DB="${POSTGRES_DB:-invoice_db}"

# Internal service wiring for single-container deployment
export DATABASE_URL="${DATABASE_URL:-jdbc:postgresql://127.0.0.1:5432/${POSTGRES_DB}}"
export DATABASE_USERNAME="${DATABASE_USERNAME:-postgres}"
export DATABASE_PASSWORD="${DATABASE_PASSWORD:-postgres}"
export OCR_SERVICE_URL="${OCR_SERVICE_URL:-http://127.0.0.1:8001}"
export OCR_ENGINE="${OCR_ENGINE:-paddle}"
export STORAGE_MODE="${STORAGE_MODE:-local}"
export STORAGE_LOCAL_DIR="${STORAGE_LOCAL_DIR:-/home/user/data/storage}"
export SERVER_PORT="${PORT:-7860}"
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:--Xmx768m -Xms256m}"

mkdir -p "$PGDATA" "$STORAGE_LOCAL_DIR"

# Initialize Postgres if needed
if [ ! -s "$PGDATA/PG_VERSION" ]; then
  echo "[hf] Initializing Postgres data dir..."
  initdb -D "$PGDATA" --username="$PGUSER" --auth=trust >/tmp/initdb.log 2>&1
  # listen only locally
  printf "\nlisten_addresses = '127.0.0.1'\nport = 5432\n" >> "$PGDATA/postgresql.conf"
fi

echo "[hf] Starting Postgres..."
pg_ctl -D "$PGDATA" -w -t 60 -o "-h 127.0.0.1 -p 5432" start >/tmp/pg.log 2>&1 || (echo "[hf] Postgres failed to start"; tail -n 200 /tmp/pg.log || true; exit 1)

# Ensure database exists
if ! psql -h 127.0.0.1 -p 5432 -U "$PGUSER" -tAc "SELECT 1 FROM pg_database WHERE datname='${POSTGRES_DB}'" postgres | grep -q 1; then
  echo "[hf] Creating database ${POSTGRES_DB}..."
  createdb -h 127.0.0.1 -p 5432 -U "$PGUSER" "$POSTGRES_DB"
fi

# Ensure pgvector extension exists (safe if already there)
psql -h 127.0.0.1 -p 5432 -U "$PGUSER" -d "$POSTGRES_DB" -c "CREATE EXTENSION IF NOT EXISTS vector;" >/dev/null 2>&1 || true

echo "[hf] Starting OCR service on 8001..."
export OMP_NUM_THREADS="${OMP_NUM_THREADS:-2}"
export OPENBLAS_NUM_THREADS="${OPENBLAS_NUM_THREADS:-2}"
export MKL_NUM_THREADS="${MKL_NUM_THREADS:-2}"
export NUMEXPR_NUM_THREADS="${NUMEXPR_NUM_THREADS:-2}"
export OCR_MAX_IMAGE_SIDE="${OCR_MAX_IMAGE_SIDE:-1600}"
cd /home/user/app/ocr-service
python3 -m uvicorn app:app --host 127.0.0.1 --port 8001 >/tmp/ocr.log 2>&1 &
OCR_PID=$!

echo "[hf] Starting backend on port ${SERVER_PORT}..."
cd /home/user/app
exec java -jar /home/user/app/app.jar
