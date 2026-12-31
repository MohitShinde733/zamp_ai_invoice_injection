# Invoice Processing System (Zamp AI Project)

Java Spring Boot application for invoice PDF processing: extraction, validation, PO matching, decisioning, and audit trace. Includes a simple role-based web UI served by the backend.

## What is implemented
- **Auth (JWT) + RBAC:** `ADMIN`, `AP_EMPLOYEE`, `VENDOR` (vendor signup is pending admin approval)
- **Invoice processing pipeline:** PDF upload (single/multiple) → text/OCR extraction → structured extraction (Spring AI) → deterministic checks → decision + full trace
- **OCR:** PDFBox text extraction for digital PDFs; **PaddleOCR-based OCR service (RapidOCR-ONNX)** for scanned PDFs; Tesseract fallback
- **Validation/decision rules:** missing fields, arithmetic, billed company, invoice age, vendor/GSTIN checks, PO match, amount/tolerance (+2% or ₹1000 overage only), duplicates, bank-details mismatch, password-protected/unreadable PDF handling
- **Outcomes:** `Approve | Hold | Review | Reject` (severity: `Reject > Review > Hold > Approve`)
- **PO management:** list/create PO manually and upload PO PDF for extraction (Admin/AP)
- **Vendor management:** list/approve/block vendors (Admin/AP)
- **Review actions:** Admin/AP can mark a run Approve/Reject/Hold (PO balances adjusted/reversed accordingly)
- **Frontend:** login + demo autofill, role-based pages (overview, upload, runs, run detail, vendors, POs, analytics), served from backend static files
- **Storage:** local file storage by default; S3-compatible storage supported via config (`STORAGE_MODE=s3`)
- **DB:** PostgreSQL (+ pgvector extension in schema/docker image) with Flyway migrations

## Project structure
- `backend/` — Spring Boot API + static frontend (`src/main/resources/static`)
- `ocr-service/` — OCR microservice (RapidOCR-ONNX / PaddleOCR models), used by backend for scanned PDFs
- `mock-data/` — sample POs and invoice PDFs (multiple test scenarios)
- `overview.md` — design/plan document
- `STARTUP.md` — startup instructions
- `docker-compose.yml` — Docker setup (Postgres + OCR service + backend)

## Prerequisites
- Docker + Docker Compose (recommended)
- OpenRouter API key (for AI structured extraction)
- For local Maven run: Java 21, Maven, Tesseract (fallback OCR)

## Configuration
Main config: `backend/src/main/resources/application.yaml` (env vars with defaults).

Important env vars:
- `OPENROUTER_API_KEY` — required for real AI extraction (without it, app can start but AI extraction falls back)
- `OPENROUTER_BASE_URL` (default: `https://openrouter.ai/api`)
- `OPENROUTER_CHAT_MODEL` (default: `openai/gpt-4o-mini`)
- `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`
- `STORAGE_MODE` (`local` default, or `s3`)
- `OCR_ENGINE` (`paddle` default) and `OCR_SERVICE_URL` (default `http://localhost:8001`)

Defaults/policy:
- Confidence threshold: `80`
- Amount tolerance: `+2% OR ₹1000` over PO remaining (whichever higher), no negative tolerance penalty
- Max invoice age: `90` days
- Default currency: `INR`

## Run with Docker (recommended)
```bash
cd /Users/lekhanashinde/Documents/Zamp_Ai_Project
export OPENROUTER_API_KEY="your-real-openrouter-key"
docker compose up --build
```

Services:
- App (UI + API): http://localhost:8080
- OCR service health: http://localhost:8001/health

See `STARTUP.md` for local-dev (Maven) startup and troubleshooting.

## Seeded demo users
On first startup (if DB is empty), backend seeds demo users:
- Admin: `admin@acme.com` / `Admin@123`
- AP Employee: `ap@acme.com` / `Ap@12345`
- Vendor: `vendor@alphasupplies.com` / `Vendor@123`

It also seeds demo vendors, POs, and vendor bank accounts.

## Main APIs
- `POST /api/auth/signup` (vendor self-signup, pending approval)
- `POST /api/auth/login`
- `GET /api/auth/me`
- `POST /api/auth/refresh`
- `GET/POST /api/vendors` (admin/ap)
- `PATCH /api/vendors/{id}/approve` (admin)
- `PATCH /api/vendors/{id}/block` (admin)
- `GET/POST /api/purchase-orders`
- `POST /api/purchase-orders/upload` (PO PDF upload + extraction)
- `POST /api/invoices/upload` (multipart PDF, supports multiple files via `file` field)
- `GET /api/runs` / `GET /api/my/runs`
- `GET /api/runs/{id}` (full trace/checks/decision)
- `GET /api/runs/{id}/trace`
- `GET /api/runs/{id}/decision`
- `POST /api/runs/{id}/review-action` (admin/ap)

## Mock scenarios (`mock-data/`)
Includes happy-flow and edge cases such as:
- 1 PO / 1 invoice, 1 PO / 2 invoices, 2 POs / 1 invoice
- rotated/messy scans
- password-protected PDF
- invalid GSTIN
- blocked vendor (active PO)
- bank-account changed
- no PO reference / implicit PO reference / PO belongs to other vendor
- amount within +tolerance / above tolerance
- small remaining amount (2-digit) closing PO
- extra/unplanned charges
- recurring rent

## Notes
- LLM is used for structured extraction assistance; final decision is rule-based/deterministic.
- Password-protected/unreadable PDFs are detected and rejected without AI hallucinated extraction.
- GSTIN/bank/vendor/PO/amount checks are validated in code; unreadable identifiers are not guessed.
