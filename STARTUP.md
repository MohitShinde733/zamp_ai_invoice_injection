# Startup Guide

This project can be run in two ways:

- **Option A (recommended): Docker Compose** — runs Postgres + OCR service + backend together.
- **Option B: Local dev** — run Postgres/OCR in Docker and run backend with Maven.

---

## Prerequisites

### Option A (Docker)
- Docker Desktop (running)
- Docker Compose (`docker compose`)

Check:

```bash
docker --version
docker compose version
```

### Option B (local dev)
- Java 21
- Maven
- Docker Desktop (for Postgres/OCR)
- Tesseract OCR (optional fallback for local debugging)

Check:

```bash
java -version
mvn -version
docker --version
tesseract --version
```

---

## Option A — Run with Docker Compose (recommended)

From the project root:

```bash
# 1) (recommended) set your OpenRouter key
# Either export it:
export OPENROUTER_API_KEY="sk-or-v1-<your-real-key>"

# Or create a .env file in the project root:
# OPENROUTER_API_KEY=sk-or-v1-<your-real-key>

# 2) Start services
docker compose up --build
```

Services started:
- `zamp-postgres` (Postgres + pgvector) on `5432`
- `zamp-ocr-service` (RapidOCR-ONNX OCR API) on `8001`
- `zamp-backend` (Spring Boot app + UI) on `8080`

Open:
- App/UI: http://localhost:8080
- Backend health: http://localhost:8080/actuator/health
- OCR health: http://localhost:8001/health

### Stop

```bash
docker compose down
```

Remove volumes too (deletes DB/storage data):

```bash
docker compose down -v
```

### If you see container-name conflicts

If Docker says a container name like `/zamp-ocr-service` already exists:

```bash
docker rm -f zamp-ocr-service zamp-postgres zamp-backend
docker compose up --build
```

---

## Option B — Local dev (Maven backend)

### 1) Start dependencies

```bash
docker compose up -d postgres ocr-service
docker ps
```

### 2) Run backend (Spring Boot)

`backend/src/main/resources/application.yaml` has local defaults that may not match Docker Postgres, so set env vars explicitly:

```bash
export DATABASE_URL="jdbc:postgresql://localhost:5432/invoice_db"
export DATABASE_USERNAME="postgres"
export DATABASE_PASSWORD="postgres"
export OCR_SERVICE_URL="http://localhost:8001"
export OPENROUTER_API_KEY="sk-or-v1-<your-real-key>"

mvn -f backend/pom.xml spring-boot:run
```

If you keep the key in `.env`, you can load it first:

```bash
set -a; source .env; set +a
```

The app will start on http://localhost:8080.

### 3) (Mac/Tesseract fallback) if you need Tesseract locally

```bash
cd backend
TESSDATA_PREFIX=/opt/homebrew/share/tessdata \
MAVEN_OPTS="-Djna.library.path=/opt/homebrew/lib" \
mvn -Dspring-boot.run.jvmArguments="-Djna.library.path=/opt/homebrew/lib" -DskipTests spring-boot:run
```

To force Tesseract instead of Paddle OCR:

```bash
export OCR_ENGINE=tesseract
```

---

## Demo login credentials

- **Admin:** `admin@acme.com` / `Admin@123`
- **AP Employee:** `ap@acme.com` / `Ap@12345`
- **Vendor:** `vendor@alphasupplies.com` / `Vendor@123`

---

## Quick test flow

1. Login as Admin/AP.
2. Upload one or more invoice PDFs from `mock-data/`.
3. Open the run detail page.
4. Verify extracted fields, checks, trace, and final decision.
5. (Admin/AP) Use review action if manual decision is needed.

---

## Useful commands

### Health checks

```bash
curl http://localhost:8080/actuator/health
curl http://localhost:8001/health
```

### Kill app on port 8080

```bash
lsof -ti:8080 | xargs kill -9
```

### View running containers

```bash
docker ps
```

### Reset DB details (keep POs and vendor bank details)

```bash
docker exec -i zamp-postgres psql -U postgres -d invoice_db -v ON_ERROR_STOP=1 <<'SQL'
BEGIN;
DELETE FROM review_actions;
DELETE FROM decisions;
DELETE FROM check_results;
DELETE FROM run_stage_logs;
DELETE FROM extracted_invoice_lines;
DELETE FROM extracted_invoices;
DELETE FROM invoice_runs;
DELETE FROM invoice_files;
DELETE FROM credit_notes;
DELETE FROM policy_chunks;
DELETE FROM policy_documents;
DELETE FROM vendor_change_requests;

UPDATE purchase_orders
SET status = 'OPEN',
    amount_billed = 0,
    amount_remaining = total_amount,
    updated_at = now();
COMMIT;
SQL
```

---

## Common issues

### `AI_EXTRACTION_FALLBACK` / AI extraction failed
- Cause: missing/invalid `OPENROUTER_API_KEY` (or OpenRouter auth failure).
- Fix: set a real key in `.env` or shell env and restart backend.
- Docker: `docker compose up -d --build backend`
- Local: export `OPENROUTER_API_KEY` before `mvn spring-boot:run`.

### `Connection to localhost:5432 refused`
- Postgres is not running or DB env vars are wrong.
- Fix: `docker compose up -d postgres` and ensure `DATABASE_USERNAME=postgres` / `DATABASE_PASSWORD=postgres`.

### `The server requested SCRAM-based authentication, but no password was provided`
- DB password env var was not passed.
- Fix: export `DATABASE_PASSWORD=postgres` (and username/url) before running Maven.

### OCR not extracting scanned PDF
- Ensure OCR service is healthy: `curl http://localhost:8001/health`.
- If running locally without OCR service, set `OCR_ENGINE=tesseract` and ensure Tesseract is installed.

### Port 8080 already in use

```bash
lsof -ti:8080 | xargs kill -9
```

### Docker container name conflict

```bash
docker rm -f zamp-ocr-service zamp-postgres zamp-backend
docker compose up --build
```
