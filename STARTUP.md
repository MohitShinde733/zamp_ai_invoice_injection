# Startup Guide

This project has two ways to run:
- **Option A (recommended / Docker):** runs Postgres + MinIO + PaddleOCR service + backend together.
- **Option B (local dev):** runs Postgres in Docker and backend with Maven on your machine.

---

## Prerequisites

### For Docker (Option A)
- Docker Desktop (running)
- Docker Compose (`docker compose`)

Check:
```bash
docker --version
docker compose version
```

### For local dev (Option B)
- Java 21
- Maven
- Docker Desktop (for Postgres)
- Tesseract OCR (fallback OCR; also useful for local debugging)

Check:
```bash
java -version
mvn -version
docker --version
tesseract --version
```

---

## Option A — Run everything with Docker (recommended)

From project root:

```bash
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project

# optional but recommended for AI extraction
export OPENROUTER_API_KEY="your-openrouter-key"

docker compose up --build
```

This starts:
- `zamp-postgres` (Postgres + pgvector) on `5432`
- `zamp-ocr-service` (OCR API, RapidOCR-ONNX / PaddleOCR models) on `8001`
- `zamp-backend` (Spring Boot app + frontend) on `8080`

Storage defaults to **local** in Docker (`/app/data/storage`, persisted in a Docker volume).  
To use S3/MinIO instead, set `STORAGE_MODE=s3` and provide `S3_ENDPOINT/S3_ACCESS_KEY/S3_SECRET_KEY/S3_BUCKET`.

Wait until backend logs show:
- `Started InvoiceApplication`

Open:
- App/UI: http://localhost:8080
- Health: http://localhost:8080/actuator/health
- OCR health: http://localhost:8001/health

### Stop Docker stack
```bash
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project
docker compose down
```

To also remove volumes (DB/storage data):
```bash
docker compose down -v
```

---

## Option B — Local dev (Maven backend)

### 1) Start Postgres
```bash
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project
docker compose up -d postgres
docker ps
```

Expected container:
- `zamp-postgres` on port `5432`

> MinIO is optional in local mode because storage defaults to local (`./data/storage`).

### 2) (Optional) Start OCR service locally
If you want the OCR service in local dev, run it (Docker):
```bash
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project
docker compose up -d --build ocr-service
curl http://localhost:8001/health
```

If you do **not** run the OCR service locally, either:
- let it fall back to Tesseract automatically (default engine is `paddle`; if service is unavailable, backend falls back to Tesseract), or
- force Tesseract:
```bash
export OCR_ENGINE=tesseract
```

### 3) Configure env (optional)
```bash
export OPENROUTER_API_KEY="your-openrouter-key"   # recommended for AI extraction
# export OCR_ENGINE=paddle                          # default
# export OCR_SERVICE_URL=http://localhost:8001      # default
# export STORAGE_MODE=local                         # default for local dev
```

Backend config file: `backend/src/main/resources/application.yaml`

Important defaults:
- DB: `jdbc:postgresql://localhost:5432/invoice_db` (user `postgres`, password `postgres`)
- Storage: local (`./data/storage`)
- OCR: `paddle` with fallback to Tesseract

### 4) Start backend (Mac command — includes Tesseract/JNA path)
```bash
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project/backend
TESSDATA_PREFIX=/opt/homebrew/share/tessdata \
MAVEN_OPTS="-Djna.library.path=/opt/homebrew/lib" \
mvn -Dspring-boot.run.jvmArguments="-Djna.library.path=/opt/homebrew/lib" -DskipTests spring-boot:run
```

Wait for:
- `Started InvoiceApplication`
- App on `http://localhost:8080`

### 5) Open frontend
- http://localhost:8080

---

## Demo Login Credentials

- **Admin:** `admin@acme.com` / `Admin@123`
- **AP Employee:** `ap@acme.com` / `Ap@12345`
- **Vendor:** `vendor@alphasupplies.com` / `Vendor@123`

---

## Quick Test Flow

1. Login as Admin/AP.
2. Upload one or more invoice PDFs from `mock-data/`.
3. Open the run detail page.
4. Verify extracted fields, checks, trace, and final decision.
5. (Admin/AP) Use review action if manual decision is needed.

---

## Useful Commands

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

### Stop only Postgres
```bash
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project
docker compose stop postgres
```

### Reset invoice/processing data (keep POs, set OPEN)
```bash
PGPASSWORD=postgres psql -U postgres -d invoice_db -h localhost <<'SQL'
BEGIN;
TRUNCATE TABLE
  review_actions,
  decisions,
  check_results,
  run_stage_logs,
  extracted_invoice_lines,
  extracted_invoices,
  invoice_runs,
  invoice_files,
  credit_notes,
  vendor_change_requests
RESTART IDENTITY CASCADE;

UPDATE purchase_orders
SET status = 'OPEN',
    amount_billed = 0,
    amount_remaining = total_amount,
    updated_at = now();
COMMIT;
SQL
```

---

## Common Issues

### 403 in Postman / API calls
- Use `Authorization: Bearer <token>` (paste raw token only in Postman Bearer Token field).
- Confirm token by logging in again: `POST /api/auth/login`.

### OCR not extracting (scanned PDF)
- **Docker mode:** ensure `zamp-ocr-service` is healthy (`curl http://localhost:8001/health`).
- **Local mode:** start OCR service or set `OCR_ENGINE=tesseract`.
- For Tesseract fallback on Mac, start backend with the Step B4 command (includes JNA/Tessdata path).
- Verify Tesseract:
```bash
tesseract --version
```

### Port 8080 already in use
```bash
lsof -ti:8080 | xargs kill -9
```

### DB connection error
- Ensure Postgres is running: `docker ps`
- Confirm creds match `backend/src/main/resources/application.yaml` (or env vars).

### OCR container is slow / first build takes long
- First Docker build downloads Python packages and bakes OCR models (expected).
- Runtime model downloads are avoided because models are baked in the OCR image.
