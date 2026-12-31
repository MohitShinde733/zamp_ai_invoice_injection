# Company Invoice Processing Policy (RAG Policy)

## 1. Purpose
This policy defines how vendor invoices are validated, matched, and decided by the automated invoice processing system for **Acme Technologies Pvt Ltd**.

## 2. Scope
Applies to all vendor-submitted invoices (PDF uploads) processed through the system.

## 3. Required Invoice Fields
An invoice should contain:
- Invoice number
- Invoice date
- Vendor/seller name
- Vendor GSTIN (seller GSTIN)
- Billed-to company name (Acme Technologies Pvt Ltd)
- PO reference (where applicable)
- Currency
- Subtotal, tax, and total amount
- Bank details (account number/last4 and IFSC) for payment verification

Missing critical fields (invoice number, date, total amount) cause HOLD. Missing billed-to or amount breakdown may trigger REVIEW.

## 4. Vendor Validation
- Vendor must exist in approved vendor master.
- Vendor GSTIN and vendor name should match the same vendor record.
- Vendor status must be **APPROVED**.
- Invoices from **BLOCKED** or unapproved vendors are not auto-approved.
- Vendor-uploaded invoices must belong to the logged-in vendor’s own vendor profile.

## 5. GSTIN Rules
- GSTIN must be valid 15-character format.
- Vendor GSTIN (seller) must not be confused with billed-to/company GSTIN (buyer).
- If GSTIN is unreadable/invalid after safe normalization, GSTIN is not used for matching and the case is flagged (HOLD/REVIEW as applicable).

## 6. PO Matching
- Invoice PO reference must match an existing PO.
- If multiple PO references are provided, all referenced POs must be found.
- PO must be OPEN and belong to the same matched vendor.
- Currency must match PO currency.

## 7. Amount and Tolerance Rules
- Default currency: INR.
- Invoice amount is checked against **PO remaining amount**.
- Overage tolerance: **+2% of PO total OR ₹1000, whichever is higher**.
- No negative tolerance penalty (underrun is allowed).
- If invoice exceeds PO remaining beyond allowed tolerance, reject.
- If PO remaining becomes very small (< ₹100), PO may be closed.

## 8. Duplicate Invoice Rules
- Duplicate detection uses normalized invoice number and vendor.
- Exact duplicate (same vendor + same invoice number + same amount + same date) on an active run is rejected.
- Corrected/resubmitted invoices are allowed after prior failed/rejected runs.

## 9. Bank Detail Verification
- Vendor bank master data must exist for verification.
- Invoice bank details (IFSC/account last4) must match vendor master.
- Missing or mismatched bank details trigger REVIEW (potential fraud/risk).

## 10. Date Rules
- Invoice date must not be in the future.
- Invoice older than **90 days** is flagged for REVIEW.

## 11. Document Quality / OCR
- Password-protected or unreadable PDFs are not processed for AI extraction.
- Scanned/image PDFs are processed via OCR.
- If OCR is unavailable, the run is put on HOLD (retry later), not auto-rejected as unreadable.
- Low extraction confidence (< 90%) requires review.

## 12. Decision Outcomes
- **APPROVE**: All required checks pass.
- **HOLD**: Missing/unreadable info; needs correction or retry.
- **REVIEW**: Risk/fraud/policy ambiguity; AP review required.
- **REJECT**: Fatal policy failure (e.g., duplicate, blocked vendor, wrong billed company, PO exceeded beyond tolerance, invalid payable document).

Severity precedence: **REJECT > REVIEW > HOLD > APPROVE**.

## 13. Audit and Traceability
For every run, the system stores:
- Original uploaded PDF
- Extracted fields and confidence
- Stage-by-stage processing trace
- Check results with evidence
- Final decision, reason, and next action
- Manual review actions (who/when/comment)
