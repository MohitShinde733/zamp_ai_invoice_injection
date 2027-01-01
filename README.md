# Zamp AI Invoice Injection / Invoice Processing System

An end-to-end invoice processing system that takes a vendor invoice PDF as input and produces a clear, reasoned decision (**Approve / Hold / Review / Reject**) with a full, visible audit trail.

The project includes a Spring Boot backend, a role-based web UI (served by the backend), a PaddleOCR-based OCR microservice for scanned PDFs, and PostgreSQL for storage.

## What this project does

AP teams manually open invoice PDFs, match them to POs, validate totals/vendors/bank details, and decide what to do. This system automates that workflow:

- **Input:** real invoice PDF(s) (single or multiple upload)
- **Process:** extract text/OCR -> structure fields (AI-assisted) -> run deterministic checks -> match vendor/PO -> decide
- **Output:** decision + check results + stage-by-stage trace + extracted data

The LLM is used only for structured extraction assistance. Final decisions are rule-based and deterministic.

## Key features

- **Auth + RBAC (JWT):** `ADMIN`, `AP_EMPLOYEE`, `VENDOR` (vendor signup is pending admin approval)
- **Invoice pipeline:** PDF upload -> PDFBox text extraction for digital PDFs -> OCR for scanned PDFs -> structured extraction -> validation checks -> decision + trace
- **OCR:** OCR microservice (`ocr-service/`, RapidOCR-ONNX / PaddleOCR models). Tesseract fallback in backend code.
- **Deterministic checks:** missing fields, arithmetic, billed company, invoice age, vendor/GSTIN matching, PO match, amount/tolerance, duplicates, bank-details verification, password-protected/unreadable PDF handling
- **Decision outcomes:** `Approve | Hold | Review | Reject`
- **Severity rule:** `Reject > Review > Hold > Approve` (all failures/warnings are listed; most severe decides)
- **PO management:** list/create PO manually and upload PO PDF for extraction (Admin/AP)
- **Vendor management:** list/approve/block vendors (Admin/AP)
- **Review actions:** Admin/AP can mark a run Approve/Reject/Hold (PO balances adjusted/reversed accordingly)
- **Frontend:** login + demo autofill, role-based pages (overview, upload, runs, run detail, vendors, POs, analytics), served from backend static files
- **Storage:** local file storage by default; S3-compatible storage supported (`STORAGE_MODE=s3`)
- **DB:** PostgreSQL (+ pgvector extension) with Flyway migrations

## Tech stack

- **Backend:** Java 21, Spring Boot 3, Spring Security (JWT), Spring Data JPA, Flyway, Spring AI (OpenAI-compatible/OpenRouter)
- **OCR service:** Python, FastAPI, RapidOCR-ONNX (`rapidocr-onnxruntime`)
- **Database:** PostgreSQL 16 + pgvector
- **Frontend:** static HTML/CSS/JS served by Spring Boot (`backend/src/main/resources/static`)
- **Infra:** Docker / Docker Compose

## Project structure

```text
.
├── backend/                  # Spring Boot API + static frontend
│   ├── src/main/java/        # Application code
│   ├── src/main/resources/   # application.yaml, Flyway migrations, static UI
│   └── Dockerfile
├── ocr-service/              # OCR microservice (RapidOCR-ONNX)
│   ├── app.py
│   ├── requirements.txt
│   └── Dockerfile
├── mock-data/                # Sample POs and invoice PDFs (test scenarios)
├── policy/                   # Policy document(s)
├── scripts/                  # Helper scripts
├── docker-compose.yml        # Local/dev Docker setup (Postgres + OCR + backend)
├── docker-compose.oracle.yml # Oracle deployment variant
├── Dockerfile                # Hugging Face / single-container build
├── start-hf.sh               # Starts Postgres + OCR + backend in one container
├── STARTUP.md                # Local startup instructions
└── README.md
```

## How it works (pipeline)

1. **Upload**: user uploads a PDF (`POST /api/invoices/upload`).
2. **Storage**: file is stored (local or S3-compatible storage).
3. **Text extraction**:
   - PDFBox tries to extract machine-readable text.
   - If scanned/low text, backend calls OCR service (`/ocr`) or falls back to Tesseract.
4. **AI structuring**: extracted text is sent to the configured OpenRouter model to produce structured invoice JSON (vendor, invoice, amounts, line items, bank details, etc.).
5. **Deterministic validation**: code validates fields and applies business rules (vendor/PO/bank/amount/duplicate/fraud checks).
6. **Decision**: checks are aggregated into a final outcome with reason and next action.
7. **Trace/audit**: run stages, checks, extraction, and decision are persisted and visible in the UI/API.

## Decision rules / checks (high level)

- **Document/readability:** password-protected/corrupt/unreadable PDFs are flagged (no hallucinated extraction for locked PDFs). Low-confidence scans go to review.
- **Invoice content:** missing invoice number/date/total -> Hold; arithmetic mismatch -> recheck/Hold; invalid GST -> Hold; billed to wrong company -> Reject; future/very old invoice -> Review.
- **Vendor/fraud:** unknown vendor -> Reject; blocked vendor -> Reject; GSTIN/name mismatches -> Review; bank account/IFSC mismatch -> Review (verify by phone using number on record); lookalike vendor/domain -> Review.
- **PO matching:** missing PO reference -> infer/review; multiple candidates -> Review; wrong/closed/other-vendor PO -> Review; one invoice over multiple POs -> allocate/review.
- **Amounts:** within +tolerance overage -> pass/approve path (recorded); exceeds PO remaining beyond +tolerance -> Reject (`PO_REMAINING_EXCEEDED`); billed qty > received -> Hold; split invoices exceed PO -> Review; extra/unplanned charges -> Review; currency mismatch -> Review.

### Default policy/config

- Confidence threshold: `80`
- Amount tolerance: `+2% OR ₹1000` over PO remaining (whichever lower, ₹1000 cap), no negative tolerance penalty
- Max invoice age: `90` days
- Default currency: `INR`

## Main APIs

- `POST /api/auth/signup` — vendor self-signup (pending approval)
- `POST /api/auth/login` — login
- `GET /api/auth/me` — current user
- `POST /api/auth/refresh` — refresh token
- `GET/POST /api/vendors` — list/create vendors (admin/ap)
- `PATCH /api/vendors/{id}/approve` — approve vendor (admin)
- `PATCH /api/vendors/{id}/block` — block vendor (admin)
- `GET/POST /api/purchase-orders` — list/create POs
- `POST /api/purchase-orders/upload` — upload PO PDF for extraction
- `POST /api/invoices/upload` — upload invoice PDF(s) (`file` multipart field, supports multiple)
- `GET /api/runs` / `GET /api/my/runs` — list runs
- `GET /api/runs/{id}` — run detail (trace/checks/decision)
- `GET /api/runs/{id}/trace` — trace
- `GET /api/runs/{id}/decision` — decision
- `POST /api/runs/{id}/review-action` — admin/ap review action

## Demo users (seeded on first startup)

- **Admin:** `admin@acme.com` / `Admin@123`
- **AP Employee:** `ap@acme.com` / `Ap@12345`
- **Vendor:** `vendor@alphasupplies.com` / `Vendor@123`

Demo vendors, POs, and vendor bank accounts are also seeded.

## Mock data / scenarios

The `mock-data/` folder contains sample POs and invoice PDFs covering scenarios such as:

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

## Configuration

Main config: `backend/src/main/resources/application.yaml` (environment variables with defaults).

Important environment variables:

- `OPENROUTER_API_KEY` — required for real AI extraction (without it, app starts but AI extraction falls back)
- `OPENROUTER_BASE_URL` (default: `https://openrouter.ai/api`)
- `OPENROUTER_CHAT_MODEL` (default: `openai/gpt-4o-mini`)
- `OPENROUTER_EMBEDDING_MODEL` (default: `openai/text-embedding-3-small`)
- `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`
- `STORAGE_MODE` (`local` default, or `s3`)
- `STORAGE_LOCAL_DIR` (default local path)
- `S3_ENDPOINT`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET`, `S3_PATH_STYLE`
- `OCR_ENGINE` (`paddle` default) and `OCR_SERVICE_URL` (default `http://localhost:8001`)
- `APP_CONFIDENCE_THRESHOLD`, `APP_AMOUNT_TOLERANCE_PERCENT`, `APP_AMOUNT_TOLERANCE_ABSOLUTE`, `APP_INVOICE_MAX_AGE_DAYS`

## Run locally

See **[STARTUP.md](./STARTUP.md)** for full local startup instructions (Docker Compose and Maven local-dev), troubleshooting, and reset commands.

## Deploy (Hugging Face Spaces, Docker)

This repo includes a single-container HF Spaces setup:

- `Dockerfile` (root) — builds the app for HF Spaces
- `start-hf.sh` — starts Postgres + OCR + backend inside one container

Basic steps:
1. Create a Hugging Face Space with SDK = Docker (CPU basic).
2. Push this repo to the Space.
3. Set secrets: `OPENROUTER_API_KEY` (required), `JWT_SECRET` (recommended).
4. App serves on port `7860` (HF Spaces default).

Notes: free Spaces are ephemeral (DB/uploads reset on restart/rebuild), and first startup is slow due to Java + OCR models.

## Notes / limitations

- Password-protected PDFs cannot be read/unlocked by the app; they are rejected/flagged without AI hallucinated extraction.
- OCR quality depends on scan quality; low-confidence/unreadable fields are routed to review.
- This is a project/demo workflow, not a hardened production deployment.
