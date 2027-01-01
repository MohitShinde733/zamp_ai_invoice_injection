package com.zamp.invoice.controller;

import com.zamp.invoice.exception.ApiException;
import com.zamp.invoice.entity.Decision;
import com.zamp.invoice.entity.ExtractedInvoice;
import com.zamp.invoice.entity.InvoiceFile;
import com.zamp.invoice.entity.InvoiceRun;
import com.zamp.invoice.repository.DecisionRepository;
import com.zamp.invoice.repository.ExtractedInvoiceRepository;
import com.zamp.invoice.repository.InvoiceFileRepository;
import com.zamp.invoice.repository.InvoiceRunRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;
import java.util.stream.Collectors;
import com.zamp.invoice.service.PoExtractionService;
import com.zamp.invoice.repository.PoLineItemRepository;
import com.zamp.invoice.entity.PurchaseOrder;
import com.zamp.invoice.repository.PurchaseOrderRepository;

@RestController
@RequestMapping("/api/purchase-orders")
public class PoController {
    private final PurchaseOrderRepository repo;
    private final PoLineItemRepository lineRepo;
    private final PoExtractionService extractionService;
    private final ExtractedInvoiceRepository extractedRepo;
    private final InvoiceRunRepository runRepo;
    private final InvoiceFileRepository fileRepo;
    private final DecisionRepository decisionRepo;

    public PoController(PurchaseOrderRepository repo, PoLineItemRepository lineRepo, PoExtractionService extractionService,
                        ExtractedInvoiceRepository extractedRepo, InvoiceRunRepository runRepo,
                        InvoiceFileRepository fileRepo, DecisionRepository decisionRepo) {
        this.repo = repo;
        this.lineRepo = lineRepo;
        this.extractionService = extractionService;
        this.extractedRepo = extractedRepo;
        this.runRepo = runRepo;
        this.fileRepo = fileRepo;
        this.decisionRepo = decisionRepo;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public List<PurchaseOrder> list() { return repo.findAll(); }

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public PurchaseOrder create(@RequestBody PurchaseOrder po) {
        po.setId(null);
        if (po.getStatus() == null) po.setStatus("OPEN");
        if (po.getAmountRemaining() == null) po.setAmountRemaining(po.getTotalAmount());
        if (po.getAmountBilled() == null) po.setAmountBilled(java.math.BigDecimal.ZERO);
        return repo.save(po);
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public Map<String, Object> upload(@RequestPart("file") MultipartFile file) {
        return extractionService.extractAndSave(file);
    }

    @PostMapping("/manual")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public Map<String, Object> manual(@RequestBody Map<String, Object> body) {
        return extractionService.saveManual(body);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public Map<String, Object> get(@PathVariable UUID id) {
        PurchaseOrder po = repo.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PO not found"));
        return Map.of("purchaseOrder", po, "lineItems", lineRepo.findByPoIdOrderByLineNoAsc(id));
    }

    @GetMapping("/{id}/invoices")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public List<Map<String, Object>> poInvoices(@PathVariable UUID id) {
        PurchaseOrder po = repo.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PO not found"));
        String poNumber = po.getPoNumber() == null ? "" : po.getPoNumber().trim().toLowerCase();
        return extractedRepo.findAll().stream()
                .filter(ex -> {
                    String raw = ex.getPoNumberRaw();
                    if (raw == null) return false;
                    String n = raw.trim().toLowerCase();
                    return n.equals(poNumber) || n.contains(poNumber);
                })
                .sorted((a,b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .map(ex -> {
                    InvoiceRun run = runRepo.findById(ex.getRunId()).orElse(null);
                    InvoiceFile file = fileRepo.findById(ex.getInvoiceFileId()).orElse(null);
                    Decision decision = decisionRepo.findByRunId(ex.getRunId()).orElse(null);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("runId", ex.getRunId());
                    m.put("invoiceFileId", ex.getInvoiceFileId());
                    m.put("fileName", file != null ? file.getOriginalFileName() : null);
                    m.put("storageKey", file != null ? file.getStorageKey() : null);
                    m.put("invoiceNumber", ex.getInvoiceNumberRaw());
                    m.put("invoiceDate", ex.getInvoiceDate());
                    m.put("totalAmount", ex.getTotalAmount());
                    m.put("currency", ex.getCurrency());
                    m.put("runStatus", run != null ? run.getRunStatus() : null);
                    m.put("outcome", decision != null ? decision.getOutcome() : (run != null ? run.getFinalOutcome() : null));
                    m.put("createdAt", ex.getCreatedAt());
                    return m;
                })
                .collect(Collectors.toList());
    }
}
