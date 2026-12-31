CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- USERS / RBAC
CREATE TABLE users (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  name VARCHAR(150) NOT NULL,
  email VARCHAR(255) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  role VARCHAR(30) NOT NULL CHECK (role IN ('ADMIN','AP_EMPLOYEE','VENDOR')),
  vendor_id UUID NULL,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- VENDORS
CREATE TABLE vendors (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  legal_name VARCHAR(255) NOT NULL,
  display_name VARCHAR(255),
  gstin VARCHAR(30),
  pan VARCHAR(30),
  email_domain VARCHAR(255),
  contact_phone VARCHAR(30),
  status VARCHAR(30) NOT NULL CHECK (status IN ('PENDING_APPROVAL','APPROVED','BLOCKED')),
  approved_at TIMESTAMPTZ NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE users ADD CONSTRAINT fk_users_vendor FOREIGN KEY (vendor_id) REFERENCES vendors(id);

CREATE TABLE vendor_bank_accounts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  vendor_id UUID NOT NULL REFERENCES vendors(id) ON DELETE CASCADE,
  account_number_encrypted VARCHAR(255) NOT NULL,
  account_number_last4 VARCHAR(4),
  ifsc VARCHAR(20),
  is_primary BOOLEAN NOT NULL DEFAULT FALSE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE vendor_change_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  vendor_id UUID NOT NULL REFERENCES vendors(id) ON DELETE CASCADE,
  requested_by_user_id UUID NOT NULL REFERENCES users(id),
  status VARCHAR(30) NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED')),
  requested_changes_json JSONB NOT NULL,
  review_comment TEXT NULL,
  reviewed_by_user_id UUID NULL REFERENCES users(id),
  reviewed_at TIMESTAMPTZ NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- PO
CREATE TABLE purchase_orders (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  po_number VARCHAR(100) NOT NULL UNIQUE,
  vendor_id UUID NOT NULL REFERENCES vendors(id),
  currency VARCHAR(3) NOT NULL DEFAULT 'INR',
  total_amount NUMERIC(14,2) NOT NULL,
  amount_billed NUMERIC(14,2) NOT NULL DEFAULT 0,
  amount_remaining NUMERIC(14,2) NOT NULL,
  status VARCHAR(30) NOT NULL CHECK (status IN ('OPEN','CLOSED','CANCELLED')),
  issue_date DATE,
  created_by UUID NULL REFERENCES users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE po_line_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  po_id UUID NOT NULL REFERENCES purchase_orders(id) ON DELETE CASCADE,
  line_no INT NOT NULL,
  description TEXT,
  quantity_ordered NUMERIC(12,3) NOT NULL,
  quantity_received NUMERIC(12,3) NOT NULL DEFAULT 0,
  unit_price NUMERIC(14,2) NOT NULL,
  tax_rate NUMERIC(5,2),
  line_amount NUMERIC(14,2) NOT NULL,
  uom VARCHAR(30),
  UNIQUE (po_id, line_no)
);

-- INVOICE FILES / RUNS
CREATE TABLE invoice_files (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  uploaded_by_user_id UUID NOT NULL REFERENCES users(id),
  vendor_id UUID NULL REFERENCES vendors(id),
  source_channel VARCHAR(30) NOT NULL CHECK (source_channel IN ('VENDOR_PORTAL','AP_UPLOAD')),
  original_file_name VARCHAR(255) NOT NULL,
  storage_bucket VARCHAR(100) NOT NULL,
  storage_key VARCHAR(500) NOT NULL,
  file_sha256 CHAR(64) NOT NULL,
  file_size_bytes BIGINT NOT NULL,
  page_count INT NULL,
  upload_status VARCHAR(30) NOT NULL CHECK (upload_status IN ('UPLOADED','FAILED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE invoice_runs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  invoice_file_id UUID NOT NULL REFERENCES invoice_files(id) ON DELETE CASCADE,
  parent_run_id UUID NULL REFERENCES invoice_runs(id),
  triggered_by_user_id UUID NULL REFERENCES users(id),
  run_status VARCHAR(30) NOT NULL CHECK (run_status IN ('QUEUED','RUNNING','COMPLETED','FAILED')),
  final_outcome VARCHAR(30) NULL CHECK (final_outcome IN ('APPROVE','HOLD','REVIEW','REJECT')),
  overall_confidence NUMERIC(5,2) NULL,
  started_at TIMESTAMPTZ NULL,
  completed_at TIMESTAMPTZ NULL,
  error_message TEXT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE extracted_invoices (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  run_id UUID NOT NULL REFERENCES invoice_runs(id) ON DELETE CASCADE,
  invoice_file_id UUID NOT NULL REFERENCES invoice_files(id) ON DELETE CASCADE,
  matched_vendor_id UUID NULL REFERENCES vendors(id),
  document_type VARCHAR(30) NOT NULL,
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
  extraction_confidence NUMERIC(5,2),
  raw_extraction_json JSONB,
  normalized_json JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE extracted_invoice_lines (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  extracted_invoice_id UUID NOT NULL REFERENCES extracted_invoices(id) ON DELETE CASCADE,
  line_no INT NOT NULL,
  description TEXT,
  quantity NUMERIC(12,3),
  unit_price NUMERIC(14,2),
  tax_amount NUMERIC(14,2),
  line_amount NUMERIC(14,2),
  matched_po_id UUID NULL REFERENCES purchase_orders(id),
  matched_po_line_id UUID NULL REFERENCES po_line_items(id)
);

CREATE TABLE run_stage_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  run_id UUID NOT NULL REFERENCES invoice_runs(id) ON DELETE CASCADE,
  stage_order INT NOT NULL,
  stage_name VARCHAR(100) NOT NULL,
  status VARCHAR(30) NOT NULL,
  message TEXT,
  details_json JSONB,
  started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  ended_at TIMESTAMPTZ NULL
);

CREATE TABLE check_results (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  run_id UUID NOT NULL REFERENCES invoice_runs(id) ON DELETE CASCADE,
  extracted_invoice_id UUID NULL REFERENCES extracted_invoices(id) ON DELETE CASCADE,
  category VARCHAR(50) NOT NULL,
  check_code VARCHAR(100) NOT NULL,
  result VARCHAR(20) NOT NULL,
  failure_outcome VARCHAR(30) NULL,
  confidence NUMERIC(5,2) NULL,
  message TEXT NOT NULL,
  evidence_json JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE decisions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  run_id UUID NOT NULL REFERENCES invoice_runs(id) ON DELETE CASCADE,
  extracted_invoice_id UUID NULL REFERENCES extracted_invoices(id) ON DELETE CASCADE,
  outcome VARCHAR(30) NOT NULL,
  decisive_reason TEXT NOT NULL,
  explanation_summary TEXT NOT NULL,
  next_action TEXT,
  all_failures_json JSONB,
  decided_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE review_actions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  run_id UUID NOT NULL REFERENCES invoice_runs(id) ON DELETE CASCADE,
  extracted_invoice_id UUID NULL REFERENCES extracted_invoices(id) ON DELETE CASCADE,
  action_by_user_id UUID NOT NULL REFERENCES users(id),
  action VARCHAR(30) NOT NULL,
  comment TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- POLICY / RAG
CREATE TABLE policy_documents (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  title VARCHAR(255) NOT NULL,
  doc_type VARCHAR(100),
  storage_bucket VARCHAR(100),
  storage_key VARCHAR(500),
  uploaded_by_user_id UUID NULL REFERENCES users(id),
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  content_text TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE policy_chunks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  policy_document_id UUID NOT NULL REFERENCES policy_documents(id) ON DELETE CASCADE,
  chunk_index INT NOT NULL,
  chunk_text TEXT NOT NULL,
  embedding vector(1536),
  search_tsv tsvector GENERATED ALWAYS AS (to_tsvector('english', coalesce(chunk_text, ''))) STORED,
  metadata_json JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX policy_chunks_embedding_idx ON policy_chunks USING hnsw (embedding vector_cosine_ops);
CREATE INDEX policy_chunks_search_tsv_idx ON policy_chunks USING gin (search_tsv);

CREATE TABLE credit_notes (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  vendor_id UUID NOT NULL REFERENCES vendors(id),
  invoice_number VARCHAR(100),
  amount NUMERIC(14,2) NOT NULL,
  status VARCHAR(30) NOT NULL CHECK (status IN ('PENDING','APPLIED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- helpful indexes
CREATE INDEX idx_users_email ON users(email);
CREATE INDEX idx_vendors_status ON vendors(status);
CREATE INDEX idx_po_vendor ON purchase_orders(vendor_id);
CREATE INDEX idx_runs_file ON invoice_runs(invoice_file_id);
CREATE INDEX idx_runs_status ON invoice_runs(run_status);
CREATE INDEX idx_extracted_run ON extracted_invoices(run_id);
CREATE INDEX idx_extracted_invoice_no ON extracted_invoices(invoice_number_normalized);
CREATE INDEX idx_stage_run ON run_stage_logs(run_id);
CREATE INDEX idx_checks_run ON check_results(run_id);
CREATE INDEX idx_decisions_run ON decisions(run_id);
