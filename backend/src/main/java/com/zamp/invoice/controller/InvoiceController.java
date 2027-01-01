package com.zamp.invoice.controller;

import com.zamp.invoice.entity.User;
import com.zamp.invoice.exception.ApiException;
import com.zamp.invoice.entity.Decision;
import com.zamp.invoice.entity.InvoiceRun;
import com.zamp.invoice.service.InvoiceProcessingService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import com.zamp.invoice.repository.CheckResultRepository;
import com.zamp.invoice.repository.DecisionRepository;
import com.zamp.invoice.repository.ExtractedInvoiceRepository;
import com.zamp.invoice.repository.InvoiceFileRepository;
import com.zamp.invoice.repository.InvoiceRunRepository;
import com.zamp.invoice.repository.ReviewActionRepository;
import com.zamp.invoice.repository.RunStageLogRepository;
import com.zamp.invoice.service.StorageService;

@RestController
@RequestMapping("/api")
public class InvoiceController {
    private final InvoiceProcessingService processingService;
    private final InvoiceRunRepository runRepo;
    private final RunStageLogRepository stageRepo;
    private final CheckResultRepository checkRepo;
    private final DecisionRepository decisionRepo;
    private final ExtractedInvoiceRepository extractedRepo;
    private final InvoiceFileRepository fileRepo;
    private final com.zamp.invoice.repository.ReviewActionRepository reviewActionRepo;
    private final StorageService storageService;

    public InvoiceController(InvoiceProcessingService processingService, InvoiceRunRepository runRepo,
                             RunStageLogRepository stageRepo, CheckResultRepository checkRepo,
                             DecisionRepository decisionRepo, ExtractedInvoiceRepository extractedRepo,
                             InvoiceFileRepository fileRepo,
                             com.zamp.invoice.repository.ReviewActionRepository reviewActionRepo,
                             StorageService storageService) {
        this.processingService = processingService;
        this.runRepo = runRepo;
        this.stageRepo = stageRepo;
        this.checkRepo = checkRepo;
        this.decisionRepo = decisionRepo;
        this.extractedRepo = extractedRepo;
        this.fileRepo = fileRepo;
        this.reviewActionRepo = reviewActionRepo;
        this.storageService = storageService;
    }

    @PostMapping(value = "/invoices/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE','VENDOR')")
    public Object upload(@RequestPart("file") MultipartFile[] files,
                         @AuthenticationPrincipal User user) {
        if (files == null || files.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "At least one PDF file is required");
        }
        if (files.length == 1) {
            return processingService.uploadAndProcess(files[0], user);
        }
        java.util.List<Map<String, Object>> results = new java.util.ArrayList<>();
        for (MultipartFile file : files) {
            try {
                Map<String, Object> r = new java.util.LinkedHashMap<>(processingService.uploadAndProcess(file, user));
                r.put("fileName", file.getOriginalFilename());
                results.add(r);
            } catch (Exception e) {
                results.add(Map.of(
                        "fileName", file.getOriginalFilename(),
                        "status", "FAILED",
                        "outcome", "REJECT",
                        "error", e.getMessage()
                ));
            }
        }
        return Map.of("count", results.size(), "results", results);
    }

    @GetMapping("/runs")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public Object listRuns() {
        return runRepo.findAllByOrderByCreatedAtDesc();
    }

    @GetMapping("/runs/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE','VENDOR')")
    public Map<String, Object> getRun(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        InvoiceRun run = runRepo.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Run not found"));
        var file = fileRepo.findById(run.getInvoiceFileId()).orElse(null);
        if (user.getRole().name().equals("VENDOR") && (file == null || !user.getVendorId().equals(file.getVendorId()))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Access denied");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("run", run);
        out.put("file", file);
        out.put("extractedInvoices", extractedRepo.findByRunId(id));
        out.put("stages", stageRepo.findByRunIdOrderByStageOrderAscStartedAtAsc(id));
        out.put("checks", checkRepo.findByRunId(id));
        out.put("decision", decisionRepo.findByRunId(id).orElse(null));
        out.put("reviewActions", reviewActionRepo.findByRunIdOrderByCreatedAtDesc(id));
        return out;
    }

    @GetMapping("/runs/{id}/trace")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public Object trace(@PathVariable UUID id) {
        return stageRepo.findByRunIdOrderByStageOrderAscStartedAtAsc(id);
    }

    @GetMapping("/runs/{id}/decision")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE','VENDOR')")
    public Decision decision(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        assertRunAccess(id, user);
        return decisionRepo.findByRunId(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Decision not found"));
    }

    private void assertRunAccess(UUID runId, User user) {
        InvoiceRun run = runRepo.findById(runId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Run not found"));
        var file = fileRepo.findById(run.getInvoiceFileId()).orElse(null);
        if (user.getRole().name().equals("VENDOR") && (file == null || user.getVendorId() == null || !user.getVendorId().equals(file.getVendorId()))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Access denied");
        }
    }

    @GetMapping("/files/{id}/download")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE','VENDOR')")
    public ResponseEntity<byte[]> downloadFile(@PathVariable UUID id, @AuthenticationPrincipal User user) {
        var file = fileRepo.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "File not found"));
        if (user.getRole().name().equals("VENDOR") && !user.getVendorId().equals(file.getVendorId())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Access denied");
        }
        byte[] bytes = storageService.download(file.getStorageKey());
        String name = file.getOriginalFileName() == null ? "invoice.pdf" : file.getOriginalFileName();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + name.replace("\"", "") + "\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(bytes);
    }

    @GetMapping("/my/runs")
    @PreAuthorize("hasRole('VENDOR')")
    public Object myRuns(@AuthenticationPrincipal User user) {
        return runRepo.findAllByOrderByCreatedAtDesc().stream().filter(r -> {
            var f = fileRepo.findById(r.getInvoiceFileId()).orElse(null);
            return f != null && user.getVendorId() != null && user.getVendorId().equals(f.getVendorId());
        }).toList();
    }

    @PostMapping("/runs/{id}/review-action")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public Map<String, Object> reviewAction(@PathVariable UUID id,
                                            @RequestBody Map<String, String> body,
                                            @AuthenticationPrincipal User user) {
        return processingService.applyReviewAction(id, body.get("action"), body.get("comment"), user);
    }
}
