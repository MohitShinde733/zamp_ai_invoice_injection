package com.zamp.invoice.controller;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final JdbcTemplate jdbc;

    public AdminController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/reset-test-data")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public Map<String, Object> resetTestData() {
        int checkResults = jdbc.update("DELETE FROM check_results");
        int reviewActions = jdbc.update("DELETE FROM review_actions");
        int decisions = jdbc.update("DELETE FROM decisions");
        int extractedLines = jdbc.update("DELETE FROM extracted_invoice_lines");
        int extractedInvoices = jdbc.update("DELETE FROM extracted_invoices");
        int runStageLogs = jdbc.update("DELETE FROM run_stage_logs");
        int creditNotes = jdbc.update("DELETE FROM credit_notes");
        int invoiceRuns = jdbc.update("DELETE FROM invoice_runs");
        int invoiceFiles = jdbc.update("DELETE FROM invoice_files");
        int vendorChangeRequests = jdbc.update("DELETE FROM vendor_change_requests");
        int policyChunks = jdbc.update("DELETE FROM policy_chunks");
        int policyDocuments = jdbc.update("DELETE FROM policy_documents");

        int posReset = jdbc.update(
                "UPDATE purchase_orders SET status='OPEN', amount_billed=0, amount_remaining=total_amount, updated_at=now()"
        );

        Map<String, Object> deleted = new LinkedHashMap<>();
        deleted.put("checkResults", checkResults);
        deleted.put("reviewActions", reviewActions);
        deleted.put("decisions", decisions);
        deleted.put("extractedInvoiceLines", extractedLines);
        deleted.put("extractedInvoices", extractedInvoices);
        deleted.put("runStageLogs", runStageLogs);
        deleted.put("creditNotes", creditNotes);
        deleted.put("invoiceRuns", invoiceRuns);
        deleted.put("invoiceFiles", invoiceFiles);
        deleted.put("vendorChangeRequests", vendorChangeRequests);
        deleted.put("policyChunks", policyChunks);
        deleted.put("policyDocuments", policyDocuments);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ok", true);
        res.put("deleted", deleted);
        res.put("posReset", posReset);
        res.put("message", "Deleted transactional data (" + invoiceRuns + " runs, " + invoiceFiles + " files) and reset " + posReset + " PO(s) to OPEN.");
        return res;
    }
}
