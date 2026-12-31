# Zamp AI Project — Invoice Processing System (Overview)

## 1. Project Summary

This project builds a **real, executable invoice-processing workflow** for a mid-size company that receives hundreds of vendor invoices every month by email as PDFs.

Today, the AP team manually:
- opens each invoice,
- finds the matching purchase order (PO) in a spreadsheet/system,
- checks whether numbers line up,
- decides what to do (approve, hold, review, reject).

This is slow, repetitive, and error-prone.

The goal is to automate this process end-to-end:
- **Input:** a real invoice PDF (upload/file input; email ingestion simulated)
- **Process:** extract, validate, match, check history, apply rules
- **Output:** a clear, reasoned decision with a full visible audit trail

The system must handle messy real-world invoices (scanned PDFs, missing fields, different formats, ambiguous PO matches) and explain every decision.

---

## 2. Problem Statement (Given)

A mid-size company receives hundreds of vendor invoices every month — all by email, all as PDFs.  
Someone on the AP team opens each one, finds the matching purchase order in a spreadsheet, checks whether the numbers line up, and decides what to do with it. It's repetitive, it's slow, and it's the kind of work where a tired person on a Friday afternoon makes expensive mistakes.

The invoices themselves are messy. Different vendors format them differently. Some are clean PDFs with machine-readable text. Some are scanned images. Line items might be itemised or bundled. Tax might be embedded or separated. PO references might be explicit or implied. And sometimes critical information is just missing — no invoice number, no date, no clear total.

On the other side is a procurement system with its own logic — approved vendors, PO amounts, tolerance thresholds, duplicate detection rules. Matching an invoice to a PO isn't always obvious. A vendor might split a single PO into multiple invoices. Amounts might be close but not exact. The process has to make a decision — and be able to explain it.

**Build a process that takes an invoice as input and produces a clear, reasoned decision as output — with everything that happened in between visible.**  
You decide what to extract, how to validate, what rules matter, and what the output looks like.

### Delivery expectation
- Build a process that **actually executes** (not a mockup/simulation).
- Accept real inputs (PDF) and produce real outputs.
- UI is part of the product (login, upload, runs, trace, review actions, vendors/POs, analytics) and is served by the backend.
- Backend and UI are connected via REST APIs.

### Implementation status (current MVP)
- Backend + UI implemented (Spring Boot + static frontend).
- Docker setup: Postgres + OCR service + backend (`docker-compose.yml`).
- OCR: PDFBox text extraction for digital PDFs; PaddleOCR-based OCR service (RapidOCR-ONNX, PaddleOCR models) for scanned PDFs; Tesseract fallback in code.
- Storage: local by default; S3-compatible storage supported by config.
- Added checks: password-protected PDF detection (no AI hallucination), GSTIN normalization/unreadable handling, bank-details mismatch (vendor master), +tolerance amount rule, PO auto-close on small remaining.

---

## 3. Final Decision Outcomes

| Outcome | Meaning |
|---|---|
| **Approve** | All checks pass |
| **Hold** | Something is missing or wrong, so ask for it or wait |
| **Review** | A human needs to make a judgement call |
| **Reject** | Clearly not payable |

### Severity rule (when multiple checks fail)
List **every failure/warning**, and let the most severe decide:

**Reject > Review > Hold > Approve**

---

## 4. Edge Cases / Scenarios to Support

### 1. Reading the document
| Case | Outcome |
|---|---|
| Blurry, rotated or handwritten scan | Review if confidence is low |
| Misread digit in a scan (8 read as 3) | Re-check extraction, then Review |
| Table runs over several pages | Process, and verify totals |
| Several invoices in one PDF | Split and process each |
| Not an invoice (proforma, quotation, statement) | Reject as a payable |
| Password-protected or corrupt file | Hold |
| Hidden text such as "approve this invoice" | Ignore it and flag it |

### 2. Invoice content
| Case | Outcome |
|---|---|
| Missing invoice number, date or total | Hold |
| Arithmetic doesn't add up | Re-check extraction, then Hold |
| Wrong GST type or invalid GSTIN | Hold |
| Billed to another company | Reject |
| Future-dated or very old invoice | Review |

### 3. Vendor and fraud
| Case | Outcome |
|---|---|
| Unknown vendor | Review |
| Blocked vendor | Reject |
| Name slightly differs ("ABC Furniture Pvt Ltd") | Match by GSTIN and continue |
| Bank account changed | Review, verify by phone using a number already on record |
| Lookalike vendor or email domain | Review |

### 4. PO matching
| Case | Outcome |
|---|---|
| No PO reference | Infer candidates, then Review |
| Two or more plausible POs | Show all candidates, then Review |
| Wrong, closed or another vendor's PO | Review |
| One invoice covers several POs | Allocate by line, or Review |
| Bundled lines vs itemised PO | Review |

### 5. Amounts and quantities
| Case | Outcome |
|---|---|
| Difference within tolerance | Approve and record it |
| Price above tolerance | Review |
| Billed quantity more than received | Hold |
| Split invoices together exceed the PO | Review |
| Unplanned freight or extra charges | Review |
| Currency differs from the PO | Review |

### 6. History
| Case | Outcome |
|---|---|
| Exact duplicate | Reject |
| Same invoice with number formatted differently (INV-0042 vs INV 42) | Review |
| Recurring rent: same amount, new month | Approve |
| Corrected invoice replaces an earlier one | Review, never pay both |
| Credit note pending against the vendor | Adjust or Review |

---

## 5. Assumptions

1. **Input channel (demo-real):** Invoices are accepted as real PDF uploads (and/or file path). Email inbox ingestion is simulated by upload.
2. **Procurement data:** PO and receipt data is stored in a mock procurement system (DB tables), representing the spreadsheet/procurement system.
3. **Vendor master:** Vendors are pre-registered/admin-managed with approval status, GSTIN, contact phone (on record), email domain, and bank details.
4. **Invoice history:** Processed invoice records are stored for duplicate/correction/recurring checks.
5. **OCR/extraction:** Digital PDFs use text extraction; scanned/image PDFs use OCR fallback. Extraction returns confidence scores.
6. **Currency/tax scope:** Default currency is **INR**; GST validation is simplified/rule-based for demo (not full legal compliance).
7. **Configurable rules (policy-driven):** Tolerance thresholds, date-age limits, confidence threshold, and rule toggles are configurable and stored in company policy/config.
8. **Human actions:** “Verify by phone” and similar actions are workflow instructions/tasks, not automated calls.
9. **Security:** PDF content is untrusted. Hidden/injected instructions inside PDFs are ignored and flagged.
10. **Execution:** Every run is a real execution with persisted stage logs, check results, and decision output.
11. **Tech stack:** Java + Spring Boot backend; Spring AI (OpenRouter) used for extraction/classification/explanation assistance.
12. **Deployment/infra:** Dockerized app; same PostgreSQL DB used for local and live (Neon/local Postgres). File storage is local by default; S3-compatible storage supported for live.

### Policy defaults (demo)
- **Confidence threshold:** `> 90%` pass gate (field/check confidence below threshold routes to Review/Hold as per rule)
- **Amount tolerance:** within **2% OR ₹1000, whichever is higher**
- **Very old invoice:** older than **90 days** => `Review`
- **Future-dated invoice:** => `Review`
- **Default currency:** `INR`

> Confidence and amount tolerance are policy-driven and should be read from company policy/config (and reflected in policy docs used by RAG).

### Mock data (prepared)
Located in `mock-data/`:
- `01-happy-flow/` — 5 POs + 5 matching invoices
- `02-one-po-two-invoices-sum-match/` — 1 PO + 2 invoices (sum matches PO)
- `03-two-pos-one-invoice-sum-match/` — 2 POs + 1 invoice (split across 2 POs)
- `04-rotated-invoice/` — 1 PO + 1 rotated (90°) invoice image/PDF
- `05-messy-invoice/` — 1 PO + 1 messy/noisy scanned-style invoice PDF

---

## 6. Tech Stack (Planned)

### Core
- **Backend:** Java + Spring Boot
- **Frontend:** Static web UI (HTML/CSS/JS) served by Spring Boot
- **AI:** Spring AI (OpenRouter, OpenAI-compatible API)
- **PDF text extraction:** PDFBox
- **OCR (scanned PDFs):** PaddleOCR-based OCR service (**RapidOCR-ONNX**, PaddleOCR models) as primary; Tesseract fallback in backend code
- **Image preprocessing (when needed):** Java preprocessing (grayscale, orientation, background flatten, denoise, deskew) — conservative/guarded
- **Database:** PostgreSQL + pgvector (**same DB for local and live**; recommended: Neon free tier)
- **Blob storage:** Local storage by default; S3-compatible object storage supported (MinIO / R2 / S3) via config
- **Auth:** Spring Security + JWT (RBAC)
- **Containerization:** Docker / Docker Compose

### AI / Model config (OpenRouter)
- **Base URL:** `https://openrouter.ai/api` (OpenAI-compatible `/v1` endpoint via Spring AI)
- **Chat model (one model for extraction, classification, explanation, reranking/decision support):** `openai/gpt-4o-mini`
- **Embedding model (RAG):** `openai/text-embedding-3-small`
- **API key:** provided via environment variable (`OPENROUTER_API_KEY`), never hardcoded

```yaml
# application config (reference)
spring:
  ai:
    openai:
      base-url: https://openrouter.ai/api
      api-key: ${OPENROUTER_API_KEY}
      chat:
        options:
          model: openai/gpt-4o-mini
      embedding:
        options:
          model: openai/text-embedding-3-small
```

### Removed / Not used (intentional)
- Kafka (not needed)
- Redis (not needed)
- NoSQL DB (PostgreSQL JSONB is enough)
- Separate MCP server (not needed; use internal Spring services/tools)
- Microservices (modular monolith is enough)

### RAG policy lookup (small policy knowledge base)
- Store company policy docs (tolerance, GST, vendor verification, approval rules)
- Retrieval: **Hybrid search** = semantic (pgvector, embeddings via `openai/text-embedding-3-small`) + keyword/BM25-style (Postgres FTS)
- **Reranking** step after merge for better relevance (using the configured chat model / scoring prompt)
- LLM (`openai/gpt-4o-mini`) uses top reranked chunks for policy-aware explanation/next action (rules still decide outcome)

---

## 7. High-Level Design (HLD)

```mermaid
flowchart TB
    %% Users
    AP[AP User / AP_EMPLOYEE] --> FE[Frontend Web App\nLogin / Upload / Runs / Review / Analytics]
    ADMIN[ADMIN] --> FE
    VENDOR[VENDOR] --> FE

    %% Frontend to backend
    FE -->|REST APIs + JWT| API[Java Spring Boot Backend]

    %% Core backend
    subgraph APP[Spring Boot Application]
        AUTH[Auth & RBAC\nADMIN / AP_EMPLOYEE / VENDOR]
        INV[Invoice Processing Service]
        VREG[Vendor Management Service]
        PO[PO Management Service]
        RULES[Validation + Decision Engine\nDeterministic rules]
        RAG[Policy RAG Service\nHybrid search + reranker]
        TRACE[Run Trace / Audit Service]

        INV --> PDF[PDF Intake\nRead bytes from storage]
        PDF --> MODE{Digital text or scanned?}
        MODE -->|Digital text| TXT[PDFBox Text Extraction]
        MODE -->|Scanned/image| OCR[PaddleOCR Service\nRapidOCR-ONNX]
        OCR -->|fallback if unavailable| TESS[Tesseract Fallback]
        TXT --> STRUCT[Spring AI Structured Extraction\nJSON schema + confidence]
        OCR --> STRUCT
        TESS --> STRUCT
        STRUCT --> RULES
        RULES --> RAG
        RULES --> TRACE
    end

    API --> AUTH
    API --> INV
    API --> VREG
    API --> PO
    API --> TRACE

    %% AI
    subgraph AI[Spring AI / Model Layer]
        LLM[LLM\nExtraction / Explanation]
        RERANK[Reranker Model\nPolicy chunk reranking]
    end
    STRUCT --> LLM
    RAG --> LLM
    RAG --> RERANK

    %% Storage
    subgraph STORE[Storage]
        FS[(File Storage\nLocal default / S3-compatible)]
        PG[(PostgreSQL\nUsers, Vendors, POs, Runs,\nChecks, Decisions, Traces,\nPolicy Chunks + pgvector)]
    end

    INV --> FS
    VREG --> PG
    PO --> PG
    INV --> PG
    RULES --> PG
    TRACE --> PG
    RAG --> PG
    RAG --> FS
```

---

## 8. Database Schema (PostgreSQL)

> Notes: Single PostgreSQL DB. JSONB is used for flexible extraction/trace payloads. pgvector is used for policy embeddings. Hybrid search uses pgvector + Postgres FTS (`tsvector`).

```sql
-- =========================
-- AUTH / RBAC
-- =========================
CREATE TABLE users (
  id UUID PRIMARY KEY,
  name VARCHAR(150) NOT NULL,
  email VARCHAR(255) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  role VARCHAR(30) NOT NULL, -- ADMIN | AP_EMPLOYEE | VENDOR
  vendor_id UUID NULL REFERENCES vendors(id), -- set only for VENDOR users
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================
-- VENDOR MASTER (ADMIN-managed)
-- =========================
CREATE TABLE vendors (
  id UUID PRIMARY KEY,
  legal_name VARCHAR(255) NOT NULL,
  display_name VARCHAR(255),
  gstin VARCHAR(30),
  pan VARCHAR(30),
  email_domain VARCHAR(255),
  contact_phone VARCHAR(30), -- number already on record
  status VARCHAR(30) NOT NULL, -- PENDING_APPROVAL | APPROVED | BLOCKED
  approved_at TIMESTAMPTZ NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE vendor_bank_accounts (
  id UUID PRIMARY KEY,
  vendor_id UUID NOT NULL REFERENCES vendors(id),
  account_number_encrypted VARCHAR(255) NOT NULL,
  account_number_last4 VARCHAR(4),
  ifsc VARCHAR(20),
  is_primary BOOLEAN NOT NULL DEFAULT FALSE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Vendor profile edit requests (vendor submits, admin approves/rejects)
CREATE TABLE vendor_change_requests (
  id UUID PRIMARY KEY,
  vendor_id UUID NOT NULL REFERENCES vendors(id),
  requested_by_user_id UUID NOT NULL REFERENCES users(id),
  status VARCHAR(30) NOT NULL, -- PENDING | APPROVED | REJECTED
  requested_changes_json JSONB NOT NULL,
  review_comment TEXT NULL,
  reviewed_by_user_id UUID NULL REFERENCES users(id),
  reviewed_at TIMESTAMPTZ NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================
-- PROCUREMENT / PO DATA (AP_EMPLOYEE-managed)
-- =========================
CREATE TABLE purchase_orders (
  id UUID PRIMARY KEY,
  po_number VARCHAR(100) NOT NULL UNIQUE,
  vendor_id UUID NOT NULL REFERENCES vendors(id),
  currency VARCHAR(3) NOT NULL DEFAULT 'INR',
  total_amount NUMERIC(14,2) NOT NULL,
  amount_billed NUMERIC(14,2) NOT NULL DEFAULT 0,
  amount_remaining NUMERIC(14,2) NOT NULL,
  status VARCHAR(30) NOT NULL, -- OPEN | CLOSED | CANCELLED
  issue_date DATE,
  created_by UUID NULL REFERENCES users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE po_line_items (
  id UUID PRIMARY KEY,
  po_id UUID NOT NULL REFERENCES purchase_orders(id),
  line_no INT NOT NULL,
  description TEXT,
  quantity_ordered NUMERIC(12,3) NOT NULL,
  quantity_received NUMERIC(12,3) NOT NULL DEFAULT 0,
  unit_price NUMERIC(14,2) NOT NULL,
  tax_rate NUMERIC(5,2),
  line_amount NUMERIC(14,2) NOT NULL,
  uom VARCHAR(30), -- Unit of Measure (PCS, KG, HOUR, BOX etc.)
  UNIQUE (po_id, line_no)
);

-- =========================
-- INVOICE FILES / RUNS (storage + processing)
-- =========================
CREATE TABLE invoice_files (
  id UUID PRIMARY KEY,
  uploaded_by_user_id UUID NOT NULL REFERENCES users(id),
  vendor_id UUID NULL REFERENCES vendors(id), -- known for vendor portal uploads
  source_channel VARCHAR(30) NOT NULL, -- VENDOR_PORTAL | AP_UPLOAD
  original_file_name VARCHAR(255) NOT NULL,
  minio_bucket VARCHAR(100) NOT NULL,
  minio_object_key VARCHAR(500) NOT NULL,
  file_sha256 CHAR(64) NOT NULL,
  file_size_bytes BIGINT NOT NULL,
  page_count INT NULL,
  upload_status VARCHAR(30) NOT NULL, -- UPLOADED | FAILED
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE invoice_runs (
  id UUID PRIMARY KEY,
  invoice_file_id UUID NOT NULL REFERENCES invoice_files(id),
  parent_run_id UUID NULL REFERENCES invoice_runs(id), -- for split multi-invoice PDFs
  triggered_by_user_id UUID NULL REFERENCES users(id),
  run_status VARCHAR(30) NOT NULL, -- QUEUED | RUNNING | COMPLETED | FAILED
  final_outcome VARCHAR(30) NULL, -- APPROVE | HOLD | REVIEW | REJECT
  overall_confidence NUMERIC(5,2) NULL, -- 0-100
  started_at TIMESTAMPTZ NULL,
  completed_at TIMESTAMPTZ NULL,
  error_message TEXT NULL
);

-- =========================
-- EXTRACTED INVOICE DATA
-- =========================
CREATE TABLE extracted_invoices (
  id UUID PRIMARY KEY,
  run_id UUID NOT NULL REFERENCES invoice_runs(id),
  invoice_file_id UUID NOT NULL REFERENCES invoice_files(id),
  matched_vendor_id UUID NULL REFERENCES vendors(id),

  document_type VARCHAR(30) NOT NULL, -- INVOICE | PROFORMA | QUOTATION | STATEMENT | OTHER
  invoice_number_raw VARCHAR(100),
  invoice_number_normalized VARCHAR(100),
  invoice_date DATE,
  po_number_raw VARCHAR(100),
  currency VARCHAR(3),
  subtotal_amount NUMERIC(14,2),
  tax_amount NUMERIC(14,2),
  total_amount NUMERIC(14,2),
  gstin VARCHAR(30),
  billed_company_name VARCHAR(255),
  bank_account_last4 VARCHAR(4),

  extraction_confidence NUMERIC(5,2), -- 0-100
  raw_extraction_json JSONB,
  normalized_json JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE extracted_invoice_lines (
  id UUID PRIMARY KEY,
  extracted_invoice_id UUID NOT NULL REFERENCES extracted_invoices(id),
  line_no INT NOT NULL,
  description TEXT,
  quantity NUMERIC(12,3),
  unit_price NUMERIC(14,2),
  tax_amount NUMERIC(14,2),
  line_amount NUMERIC(14,2),
  matched_po_id UUID NULL REFERENCES purchase_orders(id),
  matched_po_line_id UUID NULL REFERENCES po_line_items(id)
);

-- =========================
-- TRACE / CHECKS / DECISIONS
-- =========================
CREATE TABLE run_stage_logs (
  id UUID PRIMARY KEY,
  run_id UUID NOT NULL REFERENCES invoice_runs(id),
  stage_order INT NOT NULL,
  stage_name VARCHAR(100) NOT NULL,
  status VARCHAR(30) NOT NULL, -- STARTED | PASSED | FAILED | WARN | SKIPPED
  message TEXT,
  details_json JSONB,
  started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  ended_at TIMESTAMPTZ NULL
);

CREATE TABLE check_results (
  id UUID PRIMARY KEY,
  run_id UUID NOT NULL REFERENCES invoice_runs(id),
  extracted_invoice_id UUID NULL REFERENCES extracted_invoices(id),
  category VARCHAR(50) NOT NULL, -- DOCUMENT | CONTENT | VENDOR | PO | AMOUNT | HISTORY
  check_code VARCHAR(100) NOT NULL,
  result VARCHAR(20) NOT NULL, -- PASS | FAIL | WARN
  failure_outcome VARCHAR(30) NULL, -- HOLD | REVIEW | REJECT
  confidence NUMERIC(5,2) NULL,
  message TEXT NOT NULL,
  evidence_json JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE decisions (
  id UUID PRIMARY KEY,
  run_id UUID NOT NULL REFERENCES invoice_runs(id),
  extracted_invoice_id UUID NULL REFERENCES extracted_invoices(id),
  outcome VARCHAR(30) NOT NULL, -- APPROVE | HOLD | REVIEW | REJECT
  decisive_reason TEXT NOT NULL,
  explanation_summary TEXT NOT NULL,
  next_action TEXT,
  all_failures_json JSONB,
  decided_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE review_actions (
  id UUID PRIMARY KEY,
  run_id UUID NOT NULL REFERENCES invoice_runs(id),
  extracted_invoice_id UUID NULL REFERENCES extracted_invoices(id),
  action_by_user_id UUID NOT NULL REFERENCES users(id),
  action VARCHAR(30) NOT NULL, -- APPROVE | REJECT | HOLD | REQUEST_INFO | OVERRIDE
  comment TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================
-- POLICY / RAG (pgvector + hybrid search)
-- =========================
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE policy_documents (
  id UUID PRIMARY KEY,
  title VARCHAR(255) NOT NULL,
  doc_type VARCHAR(100),
  minio_bucket VARCHAR(100),
  minio_object_key VARCHAR(500),
  uploaded_by_user_id UUID NULL REFERENCES users(id),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE policy_chunks (
  id UUID PRIMARY KEY,
  policy_document_id UUID NOT NULL REFERENCES policy_documents(id),
  chunk_index INT NOT NULL,
  chunk_text TEXT NOT NULL,

  -- Semantic search
  embedding VECTOR(1536) NOT NULL, -- dimension depends on embedding model

  -- Keyword/BM25-style search (Postgres FTS)
  search_tsv tsvector GENERATED ALWAYS AS (
    to_tsvector('english', coalesce(chunk_text, ''))
  ) STORED,

  metadata_json JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX policy_chunks_embedding_idx
  ON policy_chunks USING hnsw (embedding vector_cosine_ops);

CREATE INDEX policy_chunks_search_tsv_idx
  ON policy_chunks USING gin (search_tsv);

-- =========================
-- SUPPORTING HISTORY
-- =========================
CREATE TABLE credit_notes (
  id UUID PRIMARY KEY,
  vendor_id UUID NOT NULL REFERENCES vendors(id),
  invoice_number VARCHAR(100),
  amount NUMERIC(14,2) NOT NULL,
  status VARCHAR(30) NOT NULL, -- PENDING | APPLIED
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

### Schema notes
- `uom` = **Unit of Measure** (`PCS`, `KG`, `HOUR`, `BOX`, etc.) for quantity comparison.
- Vendor bank account stores encrypted account number + last4 (no `beneficiary_name`).
- Vendor master does not store `approved_by` / `vendor_code` (kept minimal; can be added later if needed).
- Original PDFs are stored in file storage (local/S3-compatible); DB stores object references.

---

## 9. PDF Extraction & Structuring (Text + Image/Scanned)

### Extraction modes

#### A. Digital PDF (text-based)
1. Read PDF bytes from storage.
2. Extract text per page using **PDFBox**.
3. If text quality is good, use extracted text.
4. Keep page text as evidence.

#### B. Scanned/Image PDF (OCR)
1. Read PDF bytes from storage.
2. Render pages to images (e.g., 300 DPI).
3. Apply conservative preprocessing only when needed.
4. Run OCR (PaddleOCR service; Tesseract fallback).
5. Capture OCR text + confidence.
6. Keep OCR output as evidence.

### Mode selection
- Try PDFBox text extraction first.
- Fallback to OCR when text is missing/too small/garbled or key fields are not found.
- Store mode as `TEXT`, `OCR`, or `MIXED` and record confidence.

### Image enhancement (only when needed, conservative)
Recommended combo: **deskew + CLAHE + adaptive threshold** (with guard rails).

| Problem | Enhancement |
|---|---|
| Tilted scan | Deskew |
| Low contrast/shadows | CLAHE |
| Uneven lighting/faded text | Adaptive threshold |
| Noise | Mild denoise |
| Small/blurry text | Mild upscale (only if needed) |

### Guard rails per layer
| Layer | Guard rail |
|---|---|
| PDF intake | Validate PDF/size/pages; corrupt/password-protected -> Hold |
| Text extraction | Ignore hidden instructions; fallback to OCR if poor text |
| Rendering | Fixed DPI; keep original image |
| Deskew | Only when skew confidently detected; small angle limit |
| Denoise | Mild only; avoid blurring digits |
| CLAHE | Conservative clip limit; discard if OCR confidence worsens |
| Thresholding | Apply only when needed; compare profiles and keep best |
| OCR | Capture confidence; re-run once with alternate profile for low confidence |
| Spring AI structuring | Strict JSON schema; no invented values; unknown = null + warning |
| Validation/decision | Re-check once on mismatch; low confidence routes to Review/Hold |

### Structured output (required)
Raw OCR/text is kept for evidence, but rules run on **structured JSON**.

Example:
```json
{
  "documentType": "INVOICE",
  "extractionMode": "OCR",
  "overallConfidence": 0.86,
  "vendor": { "name": "ABC Furniture Pvt Ltd", "gstin": "29ABCDE1234F1Z5", "confidence": 0.93 },
  "invoice": {
    "number": "INV-0042",
    "numberNormalized": "INV0042",
    "date": "2026-04-10",
    "currency": "INR",
    "poReferences": ["PO-10091"],
    "confidence": 0.84
  },
  "billedTo": { "companyName": "Acme Pvt Ltd", "confidence": 0.90 },
  "amounts": { "subtotal": 10000.00, "tax": 1800.00, "total": 11800.00, "confidence": 0.88 },
  "lineItems": [
    {
      "description": "Office chair",
      "quantity": 2,
      "uom": "PCS",
      "unitPrice": 5000.00,
      "taxAmount": 1800.00,
      "lineAmount": 10000.00,
      "confidence": 0.82
    }
  ],
  "warnings": ["Low confidence on scanned field"]
}
```

---

## 10. End-to-End PDF Approving Pipeline

### Stage 0 — Access & intake
1. User logs in (RBAC).
2. `VENDOR` or `AP_EMPLOYEE` uploads PDF.
3. Backend validates file type/size/readability.
4. Store original PDF in file storage (local/S3-compatible).
5. Create `invoice_files` + `invoice_runs` (`RUNNING`) and stage logs.

**Outcome:** corrupt/password-protected/unreadable file -> **Hold**.

### Stage 1 — Document parsing (text/OCR)
1. Read PDF bytes from storage.
2. Extract digital text (PDFBox) or OCR scanned pages (PaddleOCR service, Tesseract fallback).
3. Detect rotation/blur/handwriting/multi-page tables.
4. Compute confidence (overall + field-level).
5. Detect hidden/suspicious prompt-like text (ignore + flag).

**Outcomes:**
- Low confidence/blur/handwritten/misread suspicion -> re-check once, then **Review** if unresolved.
- Hidden instruction text -> flag (do not follow).

### Stage 2 — Classification & structured extraction (Spring AI)
1. Send extracted text/evidence to Spring AI for strict JSON structured extraction.
2. Classify document type (invoice/proforma/quotation/statement/other).
3. Detect multiple invoices in one PDF and split into child runs/records.
4. Normalize fields (dates, amounts, currency, invoice number).

**Outcomes:**
- Non-payable document -> **Reject**.
- Multi-invoice PDF -> split and process each.

### Stage 3 — Content validation (deterministic)
1. Required fields: invoice number, date, total.
2. Arithmetic checks: line totals, subtotal+tax=total, qty*price.
3. If mismatch: re-check extraction once; still wrong -> Hold.
4. GSTIN/tax basic validation.
5. Billed-to company validation.
6. Date sanity (future-dated / very old).

**Outcomes:** missing critical fields/arithmetic/GST issues -> **Hold** (per rule); wrong billed company -> **Reject**; old/future date -> **Review**.

### Stage 4 — Vendor & fraud checks
1. Match vendor by GSTIN/name/domain.
2. Check vendor status (approved/blocked/pending/unknown).
3. Accept minor name variation when GSTIN matches.
4. Compare bank details with vendor master.
5. Detect lookalike vendor/domain.
6. Use RAG policy snippets for verification guidance/explanation.

**Outcomes:** unknown vendor/lookalike/bank change -> **Review**; blocked vendor -> **Reject**.

### Stage 5 — PO matching
1. Lookup explicit PO reference.
2. Validate PO exists/open/same vendor/currency.
3. If no PO reference, infer candidate POs (vendor/amount/date/open balance).
4. If multiple plausible POs, list all candidates.
5. Handle one invoice covering multiple POs (line allocation).
6. Handle bundled-vs-itemised mismatch (AI assist only for suggestion; uncertain -> Review).

**Outcomes:** no PO/multiple candidates/wrong-closed PO/ambiguous allocation -> **Review**.

### Stage 6 — Amount, quantity, and charges
1. Compare invoice vs PO amounts/lines.
2. Apply configurable tolerances.
3. Check billed qty vs received qty.
4. Check cumulative split invoices vs PO remaining.
5. Detect unplanned freight/extra charges.
6. Check currency match.

**Outcomes:** within tolerance -> pass (record variance); over tolerance/extra charges/currency mismatch/split overrun -> **Review**; billed > received -> **Hold**.

### Stage 7 — History / duplicate checks
1. Exact duplicate (vendor+invoice no+amount/date or file hash).
2. Near-duplicate (normalized invoice number format differs).
3. Recurring invoice pattern (e.g., monthly rent, new period).
4. Corrected invoice linkage (never pay both).
5. Pending credit note.

**Outcomes:** exact duplicate -> **Reject**; near-duplicate/corrected/credit-note -> **Review** (or adjust+review); valid recurring -> can **Approve** if other checks pass.

### Stage 8 — Decision engine (deterministic)
1. Collect all check results.
2. Apply severity precedence: **Reject > Review > Hold > Approve**.
3. Generate structured decision report + human explanation.
4. Store decision, checks, and stage trace.
5. Return result via API.

**System output includes:** extracted fields, confidence, all checks, stage trace, final outcome, decisive reason, next action.

### Stage 9 — Human review (RBAC)
- **VENDOR:** sees own invoice status and summary.
- **AP_EMPLOYEE:** sees all invoices/runs, full trace, and takes review actions (approve/reject/hold/request info/override with comment).
- **ADMIN:** full visibility + vendor/policy/user management.

---

## 11. Role-Based Frontend Plan

### Auth pages
- **Login**
- **Signup** (vendor self-registration; account/vendor can start as pending approval)
- No forgot/reset password (for now)

### Shared
- Role-based app shell (sidebar/topbar)
- Protected routes by role
- Toasts/errors/loading states
- Status badges for run outcome and processing state

### ADMIN pages
- Admin dashboard
- Vendor management (approve/block/activate, view details)
- Vendor change-request review (approve/reject vendor edit requests)
- User management (create/manage AP employees)
- Policy management (upload/index policy docs for RAG)
- All invoices/runs (audit view)
- Analytics (admin + AP employee only)

### AP_EMPLOYEE pages
- AP dashboard (pending reviews/holds)
- Upload invoice (AP_UPLOAD)
- PO management (upload/create/view POs)
- All invoices/runs list with filters
- Run detail page (PDF, extracted data, confidence, stage trace, checks, decision, next action)
- Review action panel (approve/reject/hold/request info/override + comment)
- Analytics (admin + AP employee only)

### VENDOR pages
- Vendor dashboard (my invoices/status)
- Upload invoice
- My invoices list (own only)
- Invoice status detail (limited view)
- Vendor profile (optional; edit requests go to admin)

---

## 12. Analytics Page (ADMIN + AP_EMPLOYEE only)

Suggested metrics:
- Total invoices processed
- Outcome distribution (Approve/Hold/Review/Reject)
- Auto-approved vs manual review rate
- Top failure reasons/check codes
- Vendor-wise rejection/hold counts
- Processing time averages
- OCR vs digital-text extraction ratio
- Average extraction confidence

Suggested filters:
- Date range
- Vendor
- Outcome
- Source channel (VENDOR_PORTAL / AP_UPLOAD)

---

## 13. Backend API Plan (High-Level)

### Auth
- `POST /api/auth/login`
- `POST /api/auth/signup`
- `GET /api/auth/me`

### Vendors (Admin / Vendor)
- `GET /api/vendors`
- `POST /api/vendors` (admin)
- `PATCH /api/vendors/{id}/approve|block|activate` (admin)
- `GET /api/vendor/profile` (vendor)
- `POST /api/vendor/change-requests` (vendor)
- `GET /api/vendor/change-requests` (vendor)
- `GET /api/admin/vendor-change-requests` (admin)
- `POST /api/admin/vendor-change-requests/{id}/approve` (admin)
- `POST /api/admin/vendor-change-requests/{id}/reject` (admin)

### POs
- `POST /api/purchase-orders`
- `GET /api/purchase-orders`
- `GET /api/purchase-orders/{id}`

### Invoices / Runs
- `POST /api/invoices/upload` (multipart PDF)
- `GET /api/runs`
- `GET /api/runs/{id}`
- `GET /api/runs/{id}/trace`
- `GET /api/runs/{id}/decision`
- `POST /api/runs/{id}/review-action`

### Policies / RAG
- `POST /api/policies/upload`
- `GET /api/policies`
- `POST /api/policies/reindex`

### Analytics (ADMIN, AP_EMPLOYEE)
- `GET /api/analytics/summary`
- `GET /api/analytics/outcomes`
- `GET /api/analytics/failures`

---

## 14. Non-Functional Requirements

- **Auditability:** Every decision traceable to evidence, checks, timestamps.
- **Explainability:** Human-readable reason + next action.
- **Determinism:** Same input + same data/config = same outcome.
- **Configurability:** Thresholds/rules configurable.
- **Extensibility:** Easy to add new checks/edge cases.
- **Robustness:** Graceful handling of bad PDFs/missing fields.
- **Security:** RBAC, secure uploads, untrusted PDF content handling.
- **Observability:** Stage logs and structured error details.
- **Testability:** Unit tests for rules; fixtures for edge-case PDFs.

---

## 15. Out of Scope (Current)

- Real email inbox integration (Gmail/Outlook/IMAP polling)
- Real ERP integration (SAP/Oracle/etc.)
- Production-grade handwriting recognition guarantees
- Automated phone/SMS verification
- Actual payment execution/bank transfer posting
- Full tax/legal compliance engine
- Kafka/Redis/NoSQL/microservices
- Full UI implementation in current phase (backend/API designed for it)

---

## 16. Recommended Implementation Order (MVP)

1. Spring Boot project setup + PostgreSQL + storage integration + Docker
2. Auth/RBAC (ADMIN, AP_EMPLOYEE, VENDOR)
3. Vendor master + admin approval APIs
4. PO data model + basic APIs
5. PDF upload + object storage + run creation
6. PDF text extraction + OCR fallback + confidence scoring
7. Spring AI structured extraction (strict JSON schema) via OpenRouter
8. Deterministic validation/matching/decision engine
9. Run trace + check results + decision APIs
10. Review actions + analytics APIs
11. Frontend: login/signup, role dashboards, upload, run detail, analytics
12. Deployment (live link) + demo data seeding

## 17. Live Deployment Plan (Free-Tier Friendly)

> Goal: share a live link for demo.

- **Frontend:** Vercel (free) — public live URL
- **Backend:** Render Docker web service (free) or Koyeb/Fly.io
- **Database:** Neon PostgreSQL (free, pgvector enabled) — **same DB for local and live**
- **Object storage:** local by default; S3-compatible (R2/MinIO/S3) supported for live
- **LLM:** OpenRouter API (`openai/gpt-4o-mini` + `openai/text-embedding-3-small`)

### Env vars (backend)
- `OPENROUTER_API_KEY`
- `OPENROUTER_BASE_URL=https://openrouter.ai/api`
- `OPENROUTER_CHAT_MODEL=openai/gpt-4o-mini`
- `OPENROUTER_EMBEDDING_MODEL=openai/text-embedding-3-small`
- `DATABASE_URL` / DB username/password (Neon)
- `S3_ENDPOINT`, `S3_BUCKET`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_REGION`
- `JWT_SECRET`
- `APP_CONFIDENCE_THRESHOLD=80`
- `APP_AMOUNT_TOLERANCE_PERCENT=2`
- `APP_AMOUNT_TOLERANCE_ABSOLUTE=1000`
- `APP_INVOICE_MAX_AGE_DAYS=90`

### Notes
- Render free services may sleep when idle (cold start on first request).
- Use one shared Neon DB for local and live as requested (keep seed/migration scripts idempotent).

---

## 18. Final Notes

- **Spring AI is used** (via OpenRouter), but only as an assistant for unstructured understanding (extraction/explanation/policy context).
- **Business rules remain deterministic** for final decisions.
- The system is designed to be **demo-real**, auditable, and easy to extend with more edge cases.
- Storage supports local mode and S3-compatible mode (MinIO/R2/S3) via config.
