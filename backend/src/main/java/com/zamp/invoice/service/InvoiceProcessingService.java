package com.zamp.invoice.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zamp.invoice.entity.User;
import com.zamp.invoice.exception.ApiException;
import com.zamp.invoice.model.DecisionOutcome;
import com.zamp.invoice.service.StorageService;
import com.zamp.invoice.entity.PurchaseOrder;
import com.zamp.invoice.repository.PurchaseOrderRepository;
import com.zamp.invoice.entity.Vendor;
import com.zamp.invoice.repository.VendorRepository;
import net.sourceforge.tess4j.ITessAPI;
import net.sourceforge.tess4j.Tesseract;
import net.sourceforge.tess4j.Word;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import com.zamp.invoice.entity.CheckResult;
import com.zamp.invoice.repository.CheckResultRepository;
import com.zamp.invoice.entity.Decision;
import com.zamp.invoice.repository.DecisionRepository;
import com.zamp.invoice.entity.ExtractedInvoice;
import com.zamp.invoice.repository.ExtractedInvoiceRepository;
import com.zamp.invoice.entity.InvoiceFile;
import com.zamp.invoice.repository.InvoiceFileRepository;
import com.zamp.invoice.entity.InvoiceRun;
import com.zamp.invoice.repository.InvoiceRunRepository;
import com.zamp.invoice.entity.ReviewAction;
import com.zamp.invoice.repository.ReviewActionRepository;
import com.zamp.invoice.entity.RunStageLog;
import com.zamp.invoice.repository.RunStageLogRepository;
import com.zamp.invoice.entity.VendorBankAccount;
import com.zamp.invoice.repository.VendorBankAccountRepository;

@Service
public class InvoiceProcessingService {
    private static final Logger log = LoggerFactory.getLogger(InvoiceProcessingService.class);

    private final StorageService storageService;
    private final InvoiceFileRepository fileRepo;
    private final InvoiceRunRepository runRepo;
    private final ExtractedInvoiceRepository extractedRepo;
    private final RunStageLogRepository stageRepo;
    private final CheckResultRepository checkRepo;
    private final DecisionRepository decisionRepo;
    private final com.zamp.invoice.repository.ReviewActionRepository reviewActionRepo;
    private final VendorRepository vendorRepo;
    private final com.zamp.invoice.repository.VendorBankAccountRepository vendorBankAccountRepo;
    private final PurchaseOrderRepository poRepo;
    private final ObjectMapper objectMapper;
    private final ChatClient chatClient;
    private final PaddleOcrClient paddleOcrClient;

    @Value("${app.policy.confidence-threshold}") private double confidenceThreshold;
    @Value("${app.policy.amount-tolerance-percent}") private double tolerancePercent;
    @Value("${app.policy.amount-tolerance-absolute}") private double toleranceAbsolute;
    @Value("${app.policy.invoice-max-age-days}") private long maxAgeDays;
    @Value("${app.policy.default-currency}") private String defaultCurrency;
    @Value("${app.policy.company-name}") private String companyName;
    @Value("${app.policy.company-gstin}") private String companyGstin;

    public InvoiceProcessingService(StorageService storageService, InvoiceFileRepository fileRepo,
                                    InvoiceRunRepository runRepo, ExtractedInvoiceRepository extractedRepo,
                                    RunStageLogRepository stageRepo, CheckResultRepository checkRepo,
                                    DecisionRepository decisionRepo, com.zamp.invoice.repository.ReviewActionRepository reviewActionRepo,
                                    VendorRepository vendorRepo,
                                    com.zamp.invoice.repository.VendorBankAccountRepository vendorBankAccountRepo,
                                    PurchaseOrderRepository poRepo, ObjectMapper objectMapper,
                                    ChatClient.Builder chatClientBuilder,
                                    PaddleOcrClient paddleOcrClient) {
        this.storageService = storageService;
        this.fileRepo = fileRepo;
        this.runRepo = runRepo;
        this.extractedRepo = extractedRepo;
        this.stageRepo = stageRepo;
        this.checkRepo = checkRepo;
        this.decisionRepo = decisionRepo;
        this.reviewActionRepo = reviewActionRepo;
        this.vendorRepo = vendorRepo;
        this.vendorBankAccountRepo = vendorBankAccountRepo;
        this.poRepo = poRepo;
        this.objectMapper = objectMapper;
        this.chatClient = chatClientBuilder.build();
        this.paddleOcrClient = paddleOcrClient;
    }

    @Transactional
    public Map<String, Object> uploadAndProcess(MultipartFile file, User user) {
        if (file == null || file.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "PDF file is required");
        String name = Optional.ofNullable(file.getOriginalFilename()).orElse("invoice.pdf").toLowerCase();
        if (!name.endsWith(".pdf")) throw new ApiException(HttpStatus.BAD_REQUEST, "Only PDF files are supported");
        log.info("Invoice upload received: fileName={}, sizeBytes={}, uploadedByUserId={}", name, file.getSize(), user.getId());

        try {
            byte[] bytes = file.getBytes();
            String sha = sha256(bytes);
            String key = storageService.uploadPdf(file);
            InvoiceFile invoiceFile = fileRepo.save(InvoiceFile.builder()
                    .uploadedByUserId(user.getId())
                    .vendorId(user.getVendorId())
                    .sourceChannel(user.getVendorId() != null ? "VENDOR_PORTAL" : "AP_UPLOAD")
                    .originalFileName(file.getOriginalFilename())
                    .storageBucket(storageService.bucket())
                    .storageKey(key)
                    .fileSha256(sha)
                    .fileSizeBytes(file.getSize())
                    .uploadStatus("UPLOADED")
                    .build());

            InvoiceRun run = runRepo.save(InvoiceRun.builder()
                    .invoiceFileId(invoiceFile.getId())
                    .triggeredByUserId(user.getId())
                    .runStatus("RUNNING")
                    .startedAt(OffsetDateTime.now())
                    .build());

            MDC.put("runId", run.getId().toString());
            try {
                log.info("Invoice processing started for runId={}, file={}", run.getId(), invoiceFile.getOriginalFileName());
                processRun(run, invoiceFile, bytes);
                InvoiceRun finalRun = runRepo.findById(run.getId()).orElse(run);
                log.info("Invoice processing completed for runId={}, outcome={}", finalRun.getId(), finalRun.getFinalOutcome());
                return Map.of("runId", finalRun.getId(), "status", finalRun.getRunStatus(), "outcome", finalRun.getFinalOutcome());
            } finally {
                MDC.remove("runId");
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            log.error("Unexpected error during invoice upload/process", e);
            String msg = e.getClass().getName() + ": " + e.getMessage();
            if (e.getCause() != null) msg += " | cause: " + e.getCause();
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to process invoice: " + msg);
        }
    }

    private void processRun(InvoiceRun run, InvoiceFile file, byte[] bytes) {
        List<CheckResult> checks = new ArrayList<>();
        int stageOrder = 1;
        try {
            log.info("Run processing started: runId={}, invoiceFileId={}", run.getId(), file.getId());
            logStage(run.getId(), stageOrder++, "INTAKE", "PASSED", "PDF received and stored", Map.of("fileName", file.getOriginalFileName(), "sha256", file.getFileSha256()));

            // Stage 1: extract text / OCR
            ExtractionResult extraction = extractText(bytes, run.getId(), stageOrder++);
            checks.addAll(extraction.checks());

            // If PDF is unreadable/password-protected, do NOT call AI (prevents hallucinated values)
            boolean passwordProtected = checks.stream().anyMatch(c -> "PDF_PASSWORD_PROTECTED".equals(c.getCheckCode()));
            boolean unreadable = "ERROR".equals(extraction.mode())
                    || checks.stream().anyMatch(c -> "PDF_UNREADABLE".equals(c.getCheckCode()) || "PDF_PASSWORD_PROTECTED".equals(c.getCheckCode()) || "OCR_UNAVAILABLE".equals(c.getCheckCode()));
            if (unreadable) {
                String reason = checks.stream().filter(c -> "PDF_UNREADABLE".equals(c.getCheckCode()) || "PDF_PASSWORD_PROTECTED".equals(c.getCheckCode()) || "OCR_UNAVAILABLE".equals(c.getCheckCode()))
                        .map(CheckResult::getMessage).findFirst().orElse("PDF could not be read.");
                DecisionOutcome outcome = passwordProtected ? DecisionOutcome.REJECT : DecisionOutcome.HOLD;
                String nextAction = passwordProtected
                        ? "Provide an unlocked/readable PDF and re-upload."
                        : "Document could not be fully read (OCR unavailable/unreadable). Retry after OCR service is available or upload a clearer PDF.";
                logStage(run.getId(), stageOrder++, "AI_EXTRACTION", "SKIPPED", "Skipped AI extraction because document text could not be read", Map.of("reason", reason, "outcome", outcome.name()));
                for (CheckResult c : checks) { c.setRunId(run.getId()); checkRepo.save(c); }
                decisionRepo.save(Decision.builder()
                        .runId(run.getId())
                        .outcome(outcome.name())
                        .decisiveReason(reason)
                        .explanationSummary("Outcome: " + outcome + ". " + reason + " No fields were extracted and no values were generated.")
                        .nextAction(nextAction)
                        .allFailuresJson(Map.of("checks", checks.stream().map(this::checkToMap).toList()))
                        .build());
                run.setRunStatus("COMPLETED");
                run.setFinalOutcome(outcome.name());
                run.setOverallConfidence(BigDecimal.valueOf(extraction.confidence()));
                run.setCompletedAt(OffsetDateTime.now());
                runRepo.save(run);
                logStage(run.getId(), stageOrder++, "DECISION", "PASSED", "Decision generated: " + outcome + " (unreadable/OCR issue)", Map.of("outcome", outcome.name(), "decisiveReason", reason));
                return;
            }

            // Stage 2: structured extraction via Spring AI
            log.info("Text extraction completed: runId={}, mode={}, confidence={}, textLength={}",
                    run.getId(), extraction.mode(), extraction.confidence(), extraction.text() == null ? 0 : extraction.text().length());
            if (extraction.text() == null || extraction.text().trim().length() < 20) {
                log.warn("Skipping AI extraction because extracted text is empty/unreadable: runId={}", run.getId());
                logStage(run.getId(), stageOrder++, "AI_EXTRACTION", "SKIPPED", "Skipped AI extraction because extracted text is empty/unreadable", Map.of());
                checks.add(CheckResult.builder().category("DOCUMENT").checkCode("NO_EXTRACTABLE_TEXT")
                        .result("FAIL").failureOutcome("HOLD").confidence(BigDecimal.ZERO)
                        .message("No readable text could be extracted from the document. No values were generated.")
                        .evidenceJson(Map.of()).build());
            }
            Map<String, Object> structured = (extraction.text() == null || extraction.text().trim().length() < 20)
                    ? emptyExtraction(extraction)
                    : structureWithAi(extraction.text(), run.getId(), stageOrder++, checks);
            structured.put("extractionMode", extraction.mode());
            structured.put("overallConfidence", extraction.confidence());

            // GSTIN normalization + validation (safe Z fix only; no guessing)
            validateAndNormalizeGstins(structured, run.getId(), stageOrder, checks);
            // Re-read invalid GSTIN from page image (crop/upscale + OCR) before giving up
            rereadInvalidGstins(structured, extraction.pageImages(), run.getId(), stageOrder++, checks);
            // Deterministic bank/identifier enrichment from OCR text (more reliable than AI last4).
            enrichBankDetailsFromText(structured, extraction.text(), run.getId(), stageOrder, checks);
            enrichIdentifiersFromText(structured, extraction.text(), run.getId(), stageOrder, checks);
            // Store OCR text for debugging (no schema migration; kept in JSON).
            if (extraction.text() != null) {
                String ocr = extraction.text();
                structured.put("_ocrText", ocr.length() > 20000 ? ocr.substring(0, 20000) : ocr);
                structured.put("_ocrMode", extraction.mode());
            }

            // Stage 3: normalize + persist extracted invoice
            ExtractedInvoice extracted = persistExtracted(run, file, structured, extraction.confidence());
            logStage(run.getId(), stageOrder++, "NORMALIZE", "PASSED", "Fields normalized and stored", Map.of("invoiceNumber", nv(extracted.getInvoiceNumberRaw()), "po", nv(extracted.getPoNumberRaw())));

            // Stage 4: deterministic checks
            checks.addAll(runChecks(extracted, extraction, file, run.getId(), stageOrder++));

            // Stage 5: decision
            DecisionOutcome outcome = decide(checks);
            String decisive = checks.stream()
                    .filter(c -> !"PASS".equals(c.getResult()))
                    .sorted((a,b) -> DecisionOutcome.valueOf(b.getFailureOutcome()).severity() - DecisionOutcome.valueOf(a.getFailureOutcome()).severity())
                    .map(c -> c.getCheckCode() + ": " + c.getMessage())
                    .findFirst().orElse("All checks passed");

            String explanation = buildExplanation(extracted, checks, outcome);
            String nextAction = nextAction(outcome, checks);

            for (CheckResult c : checks) { c.setRunId(run.getId()); c.setExtractedInvoiceId(extracted.getId()); checkRepo.save(c); }
            decisionRepo.save(Decision.builder()
                    .runId(run.getId())
                    .extractedInvoiceId(extracted.getId())
                    .outcome(outcome.name())
                    .decisiveReason(decisive)
                    .explanationSummary(explanation)
                    .nextAction(nextAction)
                    .allFailuresJson(Map.of("checks", checks.stream().map(this::checkToMap).toList()))
                    .build());

            if (outcome == DecisionOutcome.APPROVE) {
                applyPoUpdates(extracted);
            }

            run.setRunStatus("COMPLETED");
            run.setFinalOutcome(outcome.name());
            run.setOverallConfidence(BigDecimal.valueOf(extraction.confidence()));
            run.setCompletedAt(OffsetDateTime.now());
            runRepo.save(run);
            logStage(run.getId(), stageOrder++, "DECISION", "PASSED", "Decision generated: " + outcome.name(), Map.of("outcome", outcome.name(), "decisiveReason", decisive));
        } catch (Exception e) {
            log.error("Invoice processing failed for runId={}", run.getId(), e);
            run.setRunStatus("FAILED");
            run.setErrorMessage(e.getMessage());
            run.setCompletedAt(OffsetDateTime.now());
            runRepo.save(run);
            logStage(run.getId(), stageOrder, "ERROR", "FAILED", e.getMessage(), Map.of());
            throw new RuntimeException(e);
        }
    }

    private record ExtractionResult(String text, String mode, double confidence, List<CheckResult> checks, List<BufferedImage> pageImages) {}

    private ExtractionResult extractText(byte[] bytes, UUID runId, int stageOrder) {
        List<CheckResult> checks = new ArrayList<>();
        List<BufferedImage> pageImages = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        String mode = "TEXT";
        double confidence = 95.0;
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String pdfText = stripper.getText(doc);
            int pages = doc.getNumberOfPages();
            boolean needsOcr = false;
            if (pdfText == null || pdfText.trim().length() <= 50) {
                needsOcr = true;
            } else {
                // Mixed PDF: some pages may be scanned/images with no text layer.
                for (int p = 1; p <= pages; p++) {
                    PDFTextStripper ps = new PDFTextStripper();
                    ps.setStartPage(p);
                    ps.setEndPage(p);
                    String pageText = ps.getText(doc);
                    if (pageText == null || pageText.trim().length() < 20) { needsOcr = true; break; }
                }
            }
            if (!needsOcr) {
                text.append(pdfText);
                logStage(runId, stageOrder, "TEXT_EXTRACTION", "PASSED", "Digital text extracted with PDFBox", Map.of("chars", text.length(), "pages", pages, "textPreview", text.toString().substring(0, Math.min(1000, text.length()))));
            } else {
                mode = "OCR";
                logStage(runId, stageOrder, "TEXT_EXTRACTION", "WARN", "Little/no digital text found, falling back to OCR", Map.of());
                PDFRenderer renderer = new PDFRenderer(doc);
                boolean paddleUsed = false;

                // Preferred: PaddleOCR service (local, Docker-deployable). Fallback: Tesseract.
                if (paddleOcrClient != null && paddleOcrClient.isEnabled()) {
                    try {
                        StringBuilder ocr = new StringBuilder();
                        double confSum = 0; int confCount = 0;
                        for (int i = 0; i < pages; i++) {
                            // Lower DPI + grayscale + capped size keeps OCR fast on CPU-bound services.
                            BufferedImage rendered = renderer.renderImageWithDPI(i, 150);
                            BufferedImage gray = toGrayscale(rendered);
                            BufferedImage ocrImage = capImageSize(gray, 1600);
                            pageImages.add(ocrImage); // keep image for GSTIN re-read/crops
                            byte[] png = imageToPngBytes(ocrImage);
                            PaddleOcrClient.OcrResponse resp = paddleOcrClient.ocrPng(png);
                            String pageText = resp.text() == null ? "" : resp.text();
                            ocr.append(pageText).append("\n");
                            if (resp.confidence() > 0) { confSum += resp.confidence(); confCount++; }
                        }
                        String paddleText = ocr.toString();
                        confidence = confCount > 0 ? (confSum / confCount) : estimateOcrConfidence(paddleText);
                        if (paddleText.trim().length() > 20) {
                            text.append(paddleText);
                            paddleUsed = true;
                            logStage(runId, stageOrder, "OCR", "PASSED", "Text extracted with PaddleOCR", Map.of("engine", "paddleocr", "pages", pages, "confidence", confidence, "textPreview", paddleText.substring(0, Math.min(1000, paddleText.length()))));
                        } else {
                            logStage(runId, stageOrder, "OCR", "WARN", "PaddleOCR returned little text", Map.of("pages", pages));
                        }
                    } catch (Throwable paddleErr) {
                        logStage(runId, stageOrder, "OCR", "WARN", "PaddleOCR unavailable: " + paddleErr.getClass().getSimpleName(), Map.of("error", String.valueOf(paddleErr.getMessage())));
                        checks.add(CheckResult.builder().category("DOCUMENT").checkCode("OCR_UNAVAILABLE").result("FAIL").failureOutcome("HOLD")
                                .confidence(BigDecimal.ZERO).message("OCR service unavailable or failed: " + paddleErr.getMessage())
                                .evidenceJson(Map.of("engine", "paddleocr")).build());
                    }
                }

                if (!paddleUsed) {
                    if (paddleOcrClient != null && paddleOcrClient.isEnabled()) {
                        if (checks.stream().noneMatch(c -> "OCR_UNAVAILABLE".equals(c.getCheckCode()))) {
                            checks.add(CheckResult.builder().category("DOCUMENT").checkCode("OCR_UNAVAILABLE").result("FAIL").failureOutcome("HOLD")
                                    .confidence(BigDecimal.ZERO).message("OCR returned no usable text for scanned/image PDF (PaddleOCR).")
                                    .evidenceJson(Map.of("engine", "paddleocr")).build());
                        }
                        return new ExtractionResult(text.toString(), "ERROR", confidence, checks, pageImages);
                    }
                    try {
                        Tesseract tesseract = baseTesseract();
                        StringBuilder ocr = new StringBuilder();
                        pageImages.clear(); // will be replaced with preprocessed images
                        for (int i = 0; i < pages; i++) {
                            // render -> grayscale -> 90° orientation -> flatten bg -> denoise -> deskew -> OCR
                            BufferedImage rendered = renderer.renderImageWithDPI(i, 300);
                            BufferedImage gray = toGrayscale(rendered);
                            BufferedImage oriented = detectOrientation90(gray);
                            BufferedImage flattened = flattenBackground(oriented);
                            BufferedImage denoised = medianBlur(flattened, 3);
                            BufferedImage deskewed = deskewSmallAngle(denoised);
                            OcrResult ocrResult = ocrWithConfidence(tesseract, deskewed, checks);

                            // Safety fallback: if result is weak, try other 90° orientations (OCR-quality based)
                            if (shouldRetryOcr(ocrResult.text(), ocrResult.confidence())) {
                                OcrResult best = ocrResult;
                                for (int angle : new int[]{90, 180, 270}) {
                                    BufferedImage rot = rotateImage(gray, angle);
                                    BufferedImage f2 = flattenBackground(rot);
                                    BufferedImage d2 = medianBlur(f2, 3);
                                    BufferedImage s2 = deskewSmallAngle(d2);
                                    OcrResult cand = ocrWithConfidence(tesseract, s2, new ArrayList<>());
                                    if (ocrScore(cand.text(), cand.confidence()) > ocrScore(best.text(), best.confidence())) {
                                        best = cand;
                                    }
                                }
                                // also try raw grayscale deskewed without flatten (some scans prefer less preprocessing)
                                BufferedImage rawDeskewed = deskewSmallAngle(gray);
                                OcrResult rawCand = ocrWithConfidence(tesseract, rawDeskewed, new ArrayList<>());
                                if (ocrScore(rawCand.text(), rawCand.confidence()) > ocrScore(best.text(), best.confidence())) {
                                    best = rawCand;
                                }
                                ocrResult = best;
                            }
                            ocr.append(ocrResult.text()).append("\n");
                            pageImages.add(deskewed); // keep preprocessed image for re-read if needed
                        }
                        text.append(ocr);
                        confidence = estimateOcrConfidence(text.toString());
                    } catch (Throwable ocrErr) {
                        confidence = 40.0;
                        checks.add(CheckResult.builder().category("DOCUMENT").checkCode("OCR_UNAVAILABLE")
                                .result("WARN").failureOutcome("REVIEW").confidence(BigDecimal.valueOf(confidence))
                                .message("OCR could not run (" + ocrErr.getClass().getSimpleName() + "). Scanned PDF may need manual review.")
                                .evidenceJson(Map.of("error", String.valueOf(ocrErr.getMessage()))).build());
                        logStage(runId, stageOrder, "OCR", "WARN", "OCR unavailable: " + ocrErr.getClass().getSimpleName(), Map.of());
                        if (pdfText != null) text.append(pdfText);
                    }
                }

                if (confidence < confidenceThreshold) {
                    boolean exists = checks.stream().anyMatch(c -> "LOW_OCR_CONFIDENCE".equals(c.getCheckCode()) || "OCR_UNAVAILABLE".equals(c.getCheckCode()));
                    if (!exists) {
                        checks.add(CheckResult.builder().category("DOCUMENT").checkCode("LOW_OCR_CONFIDENCE")
                                .result("WARN").failureOutcome("REVIEW").confidence(BigDecimal.valueOf(confidence))
                                .message("OCR confidence is low (" + confidence + "%). Manual review recommended.")
                                .evidenceJson(Map.of("confidence", confidence, "threshold", confidenceThreshold)).build());
                    }
                }
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "" : e.getMessage();
            String lower = msg.toLowerCase();
            boolean passwordProtected = lower.contains("password") || lower.contains("decrypt") || lower.contains("encrypted");
            String code = passwordProtected ? "PDF_PASSWORD_PROTECTED" : "PDF_UNREADABLE";
            String human = passwordProtected
                    ? "PDF is password-protected and could not be read. No values were extracted or generated."
                    : "Unable to read/process PDF: " + msg;
            checks.add(CheckResult.builder().category("DOCUMENT").checkCode(code)
                    .result("FAIL").failureOutcome(passwordProtected ? "REJECT" : "HOLD").confidence(BigDecimal.ZERO)
                    .message(human)
                    .evidenceJson(Map.of("error", e.getClass().getSimpleName(), "detail", msg)).build());
            logStage(runId, stageOrder, "TEXT_EXTRACTION", "FAILED", human, Map.of("error", e.getClass().getSimpleName()));
            return new ExtractionResult("", "ERROR", 0, checks, List.of());
        }
        return new ExtractionResult(text.toString(), mode, confidence, checks, pageImages);
    }

    private record OcrResult(String text, double confidence) {}

    private Tesseract baseTesseract() {
        Tesseract tesseract = new Tesseract();
        String dp = System.getenv("TESSDATA_PREFIX");
        if (dp != null && !dp.isBlank()) tesseract.setDatapath(dp);
        tesseract.setLanguage("eng");
        tesseract.setOcrEngineMode(ITessAPI.TessOcrEngineMode.OEM_LSTM_ONLY);
        tesseract.setPageSegMode(ITessAPI.TessPageSegMode.PSM_AUTO);
        tesseract.setVariable("user_defined_dpi", "300");
        tesseract.setVariable("preserve_interword_spaces", "1");
        return tesseract;
    }

    private OcrResult ocrWithConfidence(Tesseract tesseract, BufferedImage image, List<CheckResult> checks) throws Exception {
        // Default: cleaned grayscale, PSM 6
        tesseract.setPageSegMode(ITessAPI.TessPageSegMode.PSM_SINGLE_BLOCK);
        String text6 = safeOcr(tesseract, image);
        double conf6 = wordConfidence(tesseract, image, text6);

        String bestText = text6;
        double bestConf = conf6;
        String bestMode = "PSM6_GRAY";

        // If low confidence / weak critical fields, retry with PSM 4
        if (shouldRetryOcr(text6, conf6)) {
            tesseract.setPageSegMode(ITessAPI.TessPageSegMode.PSM_SINGLE_COLUMN);
            String text4 = safeOcr(tesseract, image);
            double conf4 = wordConfidence(tesseract, image, text4);
            if (ocrScore(text4, conf4) > ocrScore(bestText, bestConf)) {
                bestText = text4; bestConf = conf4; bestMode = "PSM4_GRAY";
            }

            // Try binarized variant as another preprocessing option
            BufferedImage bin = binarize(image);
            tesseract.setPageSegMode(ITessAPI.TessPageSegMode.PSM_SINGLE_BLOCK);
            String textB = safeOcr(tesseract, bin);
            double confB = wordConfidence(tesseract, bin, textB);
            if (ocrScore(textB, confB) > ocrScore(bestText, bestConf)) {
                bestText = textB; bestConf = confB; bestMode = "PSM6_BIN";
            }

            // If results disagree significantly, flag for review
            if (resultsDisagree(text6, bestText)) {
                checks.add(CheckResult.builder().category("DOCUMENT").checkCode("OCR_VARIANTS_DISAGREE")
                        .result("WARN").failureOutcome("REVIEW").confidence(BigDecimal.valueOf(Math.max(0, Math.min(100, bestConf))))
                        .message("OCR variants produced different results; manual review recommended.")
                        .evidenceJson(Map.of("selectedMode", bestMode, "psm6Conf", conf6, "bestConf", bestConf)).build());
            }
        }

        // reset to default PSM for any later calls
        tesseract.setPageSegMode(ITessAPI.TessPageSegMode.PSM_SINGLE_BLOCK);
        return new OcrResult(bestText == null ? "" : bestText, bestConf);
    }

    private boolean shouldRetryOcr(String text, double conf) {
        if (conf < confidenceThreshold) return true;
        String lower = text == null ? "" : text.toLowerCase();
        int criticalHits = 0;
        for (String k : List.of("invoice", "total", "gstin", "po", "amount")) {
            if (lower.contains(k)) criticalHits++;
        }
        return criticalHits < 2; // missing key fields -> retry
    }

    private boolean resultsDisagree(String a, String b) {
        String sa = a == null ? "" : a.trim();
        String sb = b == null ? "" : b.trim();
        if (sa.isEmpty() || sb.isEmpty()) return false;
        int lenA = sa.length(); int lenB = sb.length();
        double ratio = (double) Math.min(lenA, lenB) / Math.max(lenA, lenB);
        return ratio < 0.6;
    }

    private double ocrScore(String text, double conf) {
        return conf * 0.7 + scoreOcrText(text) * 0.3;
    }

    private double wordConfidence(Tesseract tesseract, BufferedImage image, String textFallback) {
        try {
            List<Word> words = tesseract.getWords(image, ITessAPI.TessPageIteratorLevel.RIL_WORD);
            if (words == null || words.isEmpty()) return estimateOcrConfidence(textFallback);
            double sum = 0; int count = 0;
            for (Word w : words) {
                String s = w.getText();
                if (s == null || s.trim().isEmpty()) continue;
                // ignore tiny punctuation tokens
                if (s.trim().length() == 1 && !Character.isLetterOrDigit(s.trim().charAt(0))) continue;
                sum += w.getConfidence();
                count++;
            }
            if (count == 0) return estimateOcrConfidence(textFallback);
            return Math.max(0, Math.min(100, sum / count));
        } catch (Throwable e) {
            return estimateOcrConfidence(textFallback);
        }
    }

    @SuppressWarnings("unchecked")
    private void enrichIdentifiersFromText(Map<String, Object> structured, String text, UUID runId, int stageOrder, List<CheckResult> checks) {
        if (structured == null || text == null || text.isBlank()) return;

        Map<String, Object> vendor = asMap(structured.get("vendor"));
        Map<String, Object> invoice = asMap(structured.get("invoice"));

        // GSTIN: fill only when missing/invalid
        String gstin = str(vendor.get("gstin"));
        if (!isValidGstin(gstin)) {
            String found = findValidGstinInText(text);
            if (found != null) {
                vendor.put("gstin", found);
                vendor.put("gstinValid", true);
                structured.put("vendor", vendor);
                logStage(runId, stageOrder, "GSTIN_TEXT_ENRICH", "PASSED", "GSTIN filled from OCR text by deterministic regex", Map.of("gstin", found));
            }
        }

        // Invoice number: fill only when missing
        String invNo = str(invoice.get("number"));
        if (invNo == null || invNo.isBlank()) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?:invoice\\s*(?:no\\.?|number|#)|inv\\s*(?:no\\.?|#))\\s*[:\\-]?\\s*([A-Z0-9][A-Z0-9\\-/]{2,30})").matcher(text);
            if (m.find()) {
                invoice.put("number", m.group(1).trim());
                structured.put("invoice", invoice);
                logStage(runId, stageOrder, "INVOICE_NO_TEXT_ENRICH", "PASSED", "Invoice number filled from OCR text", Map.of("invoiceNumber", m.group(1).trim()));
            }
        }

        // PO references: fill only when missing
        List<String> poRefs = asStringList(invoice.get("poReferences"));
        boolean hasPo = poRefs.stream().anyMatch(x -> x != null && !x.isBlank());
        if (!hasPo) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\b(PO[-\\s]?[A-Z0-9][-A-Z0-9]{2,20})\\b").matcher(text);
            java.util.LinkedHashSet<String> found = new java.util.LinkedHashSet<>();
            while (m.find()) {
                String p = m.group(1).replaceAll("\\s+", "").toUpperCase();
                found.add(p);
            }
            if (!found.isEmpty()) {
                invoice.put("poReferences", new java.util.ArrayList<>(found));
                structured.put("invoice", invoice);
                logStage(runId, stageOrder, "PO_TEXT_ENRICH", "PASSED", "PO references filled from OCR text", Map.of("poReferences", String.join(",", found)));
            }
        }
    }

    static Map<String, String> parseBankDetailsFromText(String text) {
        Map<String, String> out = new HashMap<>();
        if (text == null || text.isBlank()) return out;

        java.util.regex.Matcher ifscM = java.util.regex.Pattern.compile("(?i)\\b([A-Z]{4}0[A-Z0-9]{6})\\b").matcher(text);
        if (ifscM.find()) out.put("ifsc", ifscM.group(1).toUpperCase());

        String acct = null;
        java.util.regex.Matcher acctM = java.util.regex.Pattern.compile("(?i)(?:account\\s*(?:no\\.?|number|#)|a/c\\s*(?:no\\.?|#)?|acct\\s*(?:no\\.?|#)?)\\s*[:\\-]?\\s*([0-9][0-9\\s\\-]{5,30}[0-9])").matcher(text);
        if (acctM.find()) {
            acct = acctM.group(1).replaceAll("[^0-9]", "");
        } else {
            java.util.regex.Matcher lineM = java.util.regex.Pattern.compile("(?im)^.*account.*$").matcher(text);
            while (lineM.find()) {
                java.util.regex.Matcher numM = java.util.regex.Pattern.compile("([0-9]{9,18})").matcher(lineM.group());
                if (numM.find()) { acct = numM.group(1); break; }
            }
        }
        if (acct != null && !acct.isBlank()) {
            out.put("accountNumber", acct);
            if (acct.length() >= 4) out.put("accountLast4", acct.substring(acct.length() - 4));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private void enrichBankDetailsFromText(Map<String, Object> structured, String text, UUID runId, int stageOrder, List<CheckResult> checks) {
        if (structured == null || text == null || text.isBlank()) return;
        Object bankObj = structured.get("bankDetails");
        Map<String, Object> bank = (bankObj instanceof Map) ? (Map<String, Object>) bankObj : new HashMap<>();
        structured.put("bankDetails", bank);

        String existingIfsc = str(bank.get("ifsc"));
        String existingLast4 = str(bank.get("accountLast4"));
        String existingAcct = str(bank.get("accountNumber"));

        Map<String, String> parsed = parseBankDetailsFromText(text);
        String ifsc = parsed.getOrDefault("ifsc", existingIfsc);
        String acct = parsed.getOrDefault("accountNumber", existingAcct);
        String last4 = existingLast4;
        if (acct != null && acct.length() >= 4) {
            last4 = acct.substring(acct.length() - 4);
        } else if (parsed.get("accountLast4") != null) {
            last4 = parsed.get("accountLast4");
        } else if (last4 != null) {
            last4 = last4.replaceAll("[^0-9]", "");
            if (last4.length() > 4) last4 = last4.substring(last4.length() - 4);
        }

        // Field-level validation: if AI last4 disagrees with deterministic last4, prefer deterministic and log.
        if (existingLast4 != null && !existingLast4.isBlank() && last4 != null && !last4.equals(existingLast4) && acct != null && !acct.isBlank()) {
            logStage(runId, stageOrder, "BANK_DETAILS_ENRICH", "WARN", "AI accountLast4 differed from deterministic value; using deterministic last4",
                    Map.of("aiLast4", existingLast4, "deterministicLast4", last4, "accountNumberPresent", true));
        }
        if (existingIfsc != null && !existingIfsc.isBlank() && ifsc != null && !ifsc.equalsIgnoreCase(existingIfsc)) {
            logStage(runId, stageOrder, "BANK_DETAILS_ENRICH", "WARN", "AI IFSC differed from deterministic value; using deterministic IFSC",
                    Map.of("aiIfsc", existingIfsc, "deterministicIfsc", ifsc));
        }

        boolean changed = false;
        if (ifsc != null && !ifsc.isBlank() && (existingIfsc == null || !ifsc.equalsIgnoreCase(existingIfsc))) { bank.put("ifsc", ifsc); changed = true; }
        if (acct != null && !acct.isBlank() && !acct.equals(existingAcct)) { bank.put("accountNumber", acct); changed = true; }
        if (last4 != null && !last4.isBlank() && !last4.equals(existingLast4)) { bank.put("accountLast4", last4); changed = true; }

        // Validate final bank fields
        if (ifsc != null && !ifsc.isBlank() && !ifsc.matches("[A-Z]{4}0[A-Z0-9]{6}")) {
            logStage(runId, stageOrder, "BANK_DETAILS_ENRICH", "WARN", "Extracted IFSC has unexpected format", Map.of("ifsc", ifsc));
        }
        if (last4 != null && !last4.isBlank() && !last4.matches("\\d{4}")) {
            logStage(runId, stageOrder, "BANK_DETAILS_ENRICH", "WARN", "Extracted accountLast4 has unexpected format", Map.of("accountLast4", last4));
        }

        if (changed) {
            logStage(runId, stageOrder, "BANK_DETAILS_ENRICH", "PASSED", "Bank details enriched deterministically from OCR text",
                    Map.of("ifsc", nv(ifsc), "accountLast4", nv(last4), "accountNumberPresent", acct != null && !acct.isBlank()));
        }
    }

    private String safeOcr(Tesseract tesseract, BufferedImage img) {
        try {
            String r = tesseract.doOCR(img);
            return r == null ? "" : r;
        } catch (Throwable e) {
            return "";
        }
    }

    private String ocrImageViaPaddle(BufferedImage img) {
        try {
            if (paddleOcrClient == null || !paddleOcrClient.isEnabled()) return "";
            byte[] png = imageToPngBytes(img);
            PaddleOcrClient.OcrResponse resp = paddleOcrClient.ocrPng(png);
            return resp == null || resp.text() == null ? "" : resp.text();
        } catch (Throwable e) {
            return "";
        }
    }

    private double scoreOcrText(String text) {
        if (text == null || text.isBlank()) return 0;
        String lower = text.toLowerCase();
        double score = 0;
        for (String k : List.of("invoice", "total", "gstin", "po", "date", "amount", "tax", "qty")) {
            if (lower.contains(k)) score += 10;
        }
        int lettersDigits = 0;
        for (int i = 0; i < text.length(); i++) if (Character.isLetterOrDigit(text.charAt(i))) lettersDigits++;
        score += Math.min(lettersDigits, 500) / 10.0;
        return score;
    }

    private BufferedImage toGrayscale(BufferedImage src) {
        BufferedImage g = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g2 = g.createGraphics();
        g2.drawImage(src, 0, 0, null);
        g2.dispose();
        return g;
    }

    // Coarse 90-degree orientation detection (before flatten/deskew). Uses projection-variance score.
    private BufferedImage detectOrientation90(BufferedImage gray) {
        BufferedImage best = gray;
        double bestScore = projectionScore(gray);
        for (int angle : new int[]{90, 180, 270}) {
            BufferedImage rotated = rotateImage(gray, angle);
            double score = projectionScore(rotated);
            // require clear improvement to avoid false rotations
            if (score > bestScore * 1.15) { bestScore = score; best = rotated; }
        }
        return best;
    }

    // Flatten background cheaply: downscale, blur, upscale, then pixel*255/background.
    private BufferedImage flattenBackground(BufferedImage gray) {
        int w = gray.getWidth();
        int h = gray.getHeight();
        int sw = Math.max(1, w / 20);
        int sh = Math.max(1, h / 20);
        BufferedImage small = new BufferedImage(sw, sh, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D gs = small.createGraphics();
        gs.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        gs.drawImage(gray, 0, 0, sw, sh, null);
        gs.dispose();
        small = boxBlurGray(small, 2); // blur small image
        BufferedImage bg = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D gb = bg.createGraphics();
        gb.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        gb.drawImage(small, 0, 0, w, h, null);
        gb.dispose();

        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int p = gray.getRaster().getSample(x, y, 0);
                int b = bg.getRaster().getSample(x, y, 0);
                if (b <= 0) b = 1;
                int v = (p * 255) / b;
                if (v > 255) v = 255;
                if (v < 0) v = 0;
                out.getRaster().setSample(x, y, 0, v);
            }
        }
        return out;
    }

    private BufferedImage medianBlur(BufferedImage gray, int k) {
        if (k <= 1) return gray;
        int w = gray.getWidth(); int h = gray.getHeight();
        int r = k / 2;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        int[] window = new int[k * k];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int n = 0;
                for (int dy = -r; dy <= r; dy++) {
                    int yy = Math.min(h - 1, Math.max(0, y + dy));
                    for (int dx = -r; dx <= r; dx++) {
                        int xx = Math.min(w - 1, Math.max(0, x + dx));
                        window[n++] = gray.getRaster().getSample(xx, yy, 0);
                    }
                }
                java.util.Arrays.sort(window, 0, n);
                out.getRaster().setSample(x, y, 0, window[n / 2]);
            }
        }
        return out;
    }

    private BufferedImage boxBlurGray(BufferedImage gray, int passes) {
        BufferedImage src = gray;
        int w = gray.getWidth(); int h = gray.getHeight();
        for (int p = 0; p < passes; p++) {
            BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int sum = 0; int count = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        int yy = y + dy; if (yy < 0 || yy >= h) continue;
                        for (int dx = -1; dx <= 1; dx++) {
                            int xx = x + dx; if (xx < 0 || xx >= w) continue;
                            sum += src.getRaster().getSample(xx, yy, 0); count++;
                        }
                    }
                    dst.getRaster().setSample(x, y, 0, sum / Math.max(1, count));
                }
            }
            src = dst;
        }
        return src;
    }

    // Deskew small angles (-3..3 degrees, 0.1 step). Find best by projection variance, rotate once.
    private BufferedImage deskewSmallAngle(BufferedImage gray) {
        double bestAngle = 0.0;
        double bestScore = projectionScore(gray);
        for (int i = -30; i <= 30; i++) {
            double angle = i / 10.0;
            if (angle == 0.0) continue;
            BufferedImage rotated = rotateImage(gray, angle);
            double score = projectionScore(rotated);
            // require clear improvement to avoid false deskew
            if (score > bestScore * 1.05) { bestScore = score; bestAngle = angle; }
        }
        if (Math.abs(bestAngle) < 0.01) return gray;
        return rotateImage(gray, bestAngle);
    }

    // Higher when text lines are level (projection variance of inverted row sums)
    private double projectionScore(BufferedImage gray) {
        int w = gray.getWidth(); int h = gray.getHeight();
        // sample for speed on large images
        int stepX = Math.max(1, w / 1000);
        int stepY = Math.max(1, h / 1000);
        double mean = 0; int n = 0;
        // compute row sums
        int rows = (h + stepY - 1) / stepY;
        double[] sums = new double[rows];
        int ri = 0;
        for (int y = 0; y < h; y += stepY) {
            double rowSum = 0;
            for (int x = 0; x < w; x += stepX) {
                rowSum += (255 - gray.getRaster().getSample(x, y, 0));
            }
            sums[ri++] = rowSum;
            mean += rowSum; n++;
        }
        if (n == 0) return 0;
        mean /= n;
        double var = 0;
        for (int i = 0; i < ri; i++) { double d = sums[i] - mean; var += d * d; }
        return var / ri;
    }

    // Optional binarized variant (not default) - used only as retry
    private BufferedImage binarize(BufferedImage gray) {
        int w = gray.getWidth(); int h = gray.getHeight();
        // Otsu threshold
        int[] hist = new int[256];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) hist[gray.getRaster().getSample(x, y, 0)]++;
        int total = w * h;
        float sum = 0; for (int t = 0; t < 256; t++) sum += t * hist[t];
        float sumB = 0; int wB = 0; int wF; float varMax = 0; int threshold = 128;
        for (int t = 0; t < 256; t++) {
            wB += hist[t]; if (wB == 0) continue;
            wF = total - wB; if (wF == 0) break;
            sumB += (float) (t * hist[t]);
            float mB = sumB / wB; float mF = (sum - sumB) / wF;
            float varBetween = (float) wB * (float) wF * (mB - mF) * (mB - mF);
            if (varBetween > varMax) { varMax = varBetween; threshold = t; }
        }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            out.getRaster().setSample(x, y, 0, gray.getRaster().getSample(x, y, 0) > threshold ? 255 : 0);
        }
        return out;
    }

    private BufferedImage rotateImage(BufferedImage src, double angleDegrees) {
        double radians = Math.toRadians(angleDegrees);
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = (Math.abs(angleDegrees) % 180) != 0;
        int newW = swap ? h : w;
        int newH = swap ? w : h;
        int type = src.getType() == BufferedImage.TYPE_BYTE_GRAY ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_INT_RGB;
        BufferedImage rotated = new BufferedImage(newW, newH, type);
        Graphics2D g2d = rotated.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2d.setColor(java.awt.Color.WHITE);
        g2d.fillRect(0, 0, newW, newH);
        g2d.translate((newW - w) / 2.0, (newH - h) / 2.0);
        g2d.rotate(radians, w / 2.0, h / 2.0);
        g2d.drawImage(src, 0, 0, null);
        g2d.dispose();
        return rotated;
    }

    private double estimateOcrConfidence(String text) {
        if (text == null || text.isBlank()) return 0;
        int total = text.length();
        int good = 0;
        for (char c : text.toCharArray()) if (Character.isLetterOrDigit(c) || " .,:-/\n".indexOf(c) >= 0) good++;
        double ratio = (double) good / total;
        // heuristic: clean OCR text tends to have high ratio
        double score = Math.max(0, Math.min(99, 60 + ratio * 40));
        // penalize if key markers missing
        String lower = text.toLowerCase();
        if (!lower.contains("invoice")) score -= 10;
        if (!lower.contains("total")) score -= 10;
        return Math.max(0, Math.round(score * 100.0) / 100.0);
    }

    private Map<String, Object> structureWithAi(String text, UUID runId, int stageOrder, List<CheckResult> checks) {
        String prompt = """
                You are an invoice extraction engine. Extract invoice data from the text below.
                Return ONLY valid JSON (no markdown) with this schema:
                {
                  "documentType":"INVOICE|PROFORMA|QUOTATION|STATEMENT|OTHER",
                  "vendor":{"name":"","gstin":"","email":"","confidence":0.0},
                  "invoice":{"number":"","date":"YYYY-MM-DD or null","currency":"INR","poReferences":[""],"confidence":0.0},
                  "billedTo":{"name":"","gstin":"","confidence":0.0},
                  "amounts":{"subtotal":0,"tax":0,"total":0,"confidence":0.0},
                  "lineItems":[{"description":"","quantity":0,"uom":"","unitPrice":0,"taxAmount":0,"lineAmount":0,"confidence":0.0}],
                  "bankDetails":{"accountLast4":"","ifsc":"","confidence":0.0},
                  "warnings":[]
                }
                If a value is missing/uncertain use null and add warning. Do not invent values.
                Copy identifiers character by character. Never insert or fix characters.
                Do not generate or guess any value yourself. Use only what is explicitly present in the text.
                If the text is empty, unreadable, or does not contain invoice data, return documentType "OTHER", all fields null/empty, and add a warning.
                TEXT:
                """ + text;
        try {
            log.info("Invoice AI request prompt: {}", prompt);
            String response = chatClient.prompt().user(prompt).call().content();
            log.info("Invoice AI response: {}", response);
            String json = extractJson(response);
            Map<String, Object> map = objectMapper.readValue(json, new TypeReference<>() {});
            logStage(runId, stageOrder, "AI_EXTRACTION", "PASSED", "Structured extraction completed", Map.of("documentType", String.valueOf(map.get("documentType"))));
            return map;
        } catch (Exception e) {
            log.warn("Invoice AI extraction failed, using fallback parser. runId={}", runId, e);
            logStage(runId, stageOrder, "AI_EXTRACTION", "WARN", "AI extraction failed, using fallback parser: " + e.getMessage(), Map.of());
            checks.add(CheckResult.builder().category("DOCUMENT").checkCode("AI_EXTRACTION_FALLBACK")
                    .result("WARN").failureOutcome("REVIEW").confidence(BigDecimal.valueOf(50))
                    .message("AI extraction failed; fallback parser used. Manual review recommended.")
                    .evidenceJson(Map.of("error", e.getMessage())).build());
            return fallbackParse(text);
        }
    }

    private static boolean isValidGstin(String gstin) {
        return gstin != null && GSTIN_PATTERN.matcher(gstin.trim().toUpperCase()).matches();
    }

    private static final java.util.regex.Pattern GSTIN_PATTERN =
            java.util.regex.Pattern.compile("\\d{2}[A-Z]{5}\\d{4}[A-Z][1-9A-Z]Z[0-9A-Z]");

    private static String normalizeGstin(String raw) {
        if (raw == null) return null;
        String s = raw.replaceAll("\\s", "").toUpperCase();
        if (s.isBlank()) return null;
        // only safe repair: 14th char of regular GSTIN must be 'Z'
        if (s.length() == 15 && s.charAt(13) == '2') {
            s = s.substring(0, 13) + "Z" + s.substring(14);
        }
        return s;
    }

    private void validateAndNormalizeGstins(Map<String, Object> structured, UUID runId, int stageOrder, List<CheckResult> checks) {
        // Guard: AI sometimes picks the buyer/company GSTIN as vendor GSTIN.
        try {
            Map<String,Object> vendor = asMap(structured.get("vendor"));
            Map<String,Object> billed = asMap(structured.get("billedTo"));
            String vG = str(vendor.get("gstin"));
            String bG = str(billed.get("gstin"));
            String billedName = str(billed.get("name"));
            if (vG != null && bG != null && vG.equalsIgnoreCase(bG)) {
                // If billed-to looks like our company, vendor GSTIN is likely wrong.
                String bn = normalizeName(billedName);
                String cn = normalizeName(companyName);
                if ((!bn.isBlank() && (bn.contains(cn) || cn.contains(bn))) || bn.isBlank()) {
                    vendor.put("gstin", null);
                    vendor.put("gstinValid", false);
                    vendor.put("gstinRaw", vG);
                    structured.put("vendor", vendor);
                    checks.add(CheckResult.builder().category("DOCUMENT").checkCode("GSTIN_VENDOR_BUYER_CONFLICT").result("FAIL").failureOutcome("REVIEW")
                            .confidence(BigDecimal.valueOf(90)).message("Vendor GSTIN same as billed-to/company GSTIN; vendor GSTIN cleared for safety")
                            .evidenceJson(Map.of("gstin", vG)).build());
                }
            }
        } catch (Exception ignored) {}
        normalizeGstinField(structured, "vendor", "vendorGstin", runId, stageOrder, checks);
        normalizeGstinField(structured, "billedTo", "billedToGstin", runId, stageOrder, checks);
    }

    @SuppressWarnings("unchecked")
    private void rereadInvalidGstins(Map<String, Object> structured, List<BufferedImage> pageImages, UUID runId, int stageOrder, List<CheckResult> checks) {
        rereadInvalidGstinField(structured, "vendor", "vendorGstin", pageImages, runId, stageOrder, checks);
        rereadInvalidGstinField(structured, "billedTo", "billedToGstin", pageImages, runId, stageOrder, checks);
    }

    @SuppressWarnings("unchecked")
    private void rereadInvalidGstinField(Map<String, Object> structured, String section, String label, List<BufferedImage> pageImages,
                                         UUID runId, int stageOrder, List<CheckResult> checks) {
        Object secObj = structured.get(section);
        if (!(secObj instanceof Map)) return;
        Map<String, Object> sec = (Map<String, Object>) secObj;
        Object valid = sec.get("gstinValid");
        if (!Boolean.FALSE.equals(valid)) return; // only when invalid
        String original = sec.get("gstinRaw") != null ? str(sec.get("gstinRaw")) : str(sec.get("gstin"));
        if (pageImages == null || pageImages.isEmpty()) return;

        String reread = null;
        try {
            if (paddleOcrClient != null && paddleOcrClient.isEnabled()) {
                for (BufferedImage img : pageImages) {
                    BufferedImage top = cropRegion(img, 0.0, 0.0, 1.0, 0.55);
                    BufferedImage topUp = scaleImage(top, 2.0);
                    String text = ocrImageViaPaddle(topUp);
                    reread = findValidGstinInText(text);
                    if (reread != null) break;
                    BufferedImage up = scaleImage(img, 2.0);
                    text = ocrImageViaPaddle(up);
                    reread = findValidGstinInText(text);
                    if (reread != null) break;
                }
            } else {
                Tesseract tesseract = baseTesseract();
                for (BufferedImage img : pageImages) {
                    // Pass 1: crop top region (GSTIN usually near header), upscale 2x, OCR
                    BufferedImage top = cropRegion(img, 0.0, 0.0, 1.0, 0.55);
                    BufferedImage topUp = scaleImage(top, 2.0);
                    tesseract.setPageSegMode(ITessAPI.TessPageSegMode.PSM_SINGLE_BLOCK);
                    String text = safeOcr(tesseract, topUp);
                    reread = findValidGstinInText(text);
                    if (reread != null) break;

                    // Pass 2: full image upscaled, OCR
                    BufferedImage up = scaleImage(img, 2.0);
                    tesseract.setPageSegMode(ITessAPI.TessPageSegMode.PSM_AUTO);
                    text = safeOcr(tesseract, up);
                    reread = findValidGstinInText(text);
                    if (reread != null) break;
                }
            }
        } catch (Throwable e) {
            logStage(runId, stageOrder, "GSTIN_REREAD", "WARN", "GSTIN re-read failed: " + e.getMessage(), Map.of("field", label));
        }

        if (reread != null && GSTIN_PATTERN.matcher(reread).matches()) {
            sec.put("gstin", reread);
            sec.put("gstinValid", true);
            sec.put("gstinReread", true);
            // remove previous GSTIN_UNREADABLE for this field
            checks.removeIf(c -> "GSTIN_UNREADABLE".equals(c.getCheckCode()) && label.equals(String.valueOf(c.getEvidenceJson() == null ? "" : c.getEvidenceJson().get("field"))));
            logStage(runId, stageOrder, "GSTIN_REREAD", "PASSED", "Re-read " + label + " successfully", Map.of("field", label, "original", nv(original), "reread", reread));
        } else {
            logStage(runId, stageOrder, "GSTIN_REREAD", "WARN", "Could not re-read " + label + " as valid GSTIN", Map.of("field", label, "original", nv(original)));
            // ensure GSTIN_UNREADABLE exists (it was added by normalization); keep it
        }
    }

    private String findValidGstinInText(String text) {
        if (text == null || text.isBlank()) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[0-9A-Z]{15}").matcher(text.toUpperCase().replaceAll("[^A-Z0-9]", " "));
        // scan tokens/normalized text for valid GSTIN
        String cleaned = text.toUpperCase().replaceAll("[^A-Z0-9]", "");
        // sliding window over cleaned string
        for (int i = 0; i + 15 <= cleaned.length(); i++) {
            String cand = cleaned.substring(i, i + 15);
            String norm = normalizeGstin(cand);
            if (norm != null && GSTIN_PATTERN.matcher(norm).matches()) return norm;
        }
        // also try raw matches from original (with possible spaces)
        java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(?i)\\b([0-9]{2}[A-Z0-9\\s]{11,20})\\b").matcher(text);
        while (m2.find()) {
            String norm = normalizeGstin(m2.group(1));
            if (norm != null && GSTIN_PATTERN.matcher(norm).matches()) return norm;
        }
        return null;
    }

    private BufferedImage cropRegion(BufferedImage src, double xPct, double yPct, double wPct, double hPct) {
        int x = (int) Math.max(0, Math.round(src.getWidth() * xPct));
        int y = (int) Math.max(0, Math.round(src.getHeight() * yPct));
        int w = (int) Math.min(src.getWidth() - x, Math.round(src.getWidth() * wPct));
        int h = (int) Math.min(src.getHeight() - y, Math.round(src.getHeight() * hPct));
        if (w <= 0 || h <= 0) return src;
        return src.getSubimage(x, y, w, h);
    }

    private byte[] imageToPngBytes(BufferedImage image) throws Exception {
        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        ImageIO.write(image, "png", baos);
        return baos.toByteArray();
    }

    private BufferedImage scaleImage(BufferedImage src, double factor) {
        int w = Math.max(1, (int) Math.round(src.getWidth() * factor));
        int h = Math.max(1, (int) Math.round(src.getHeight() * factor));
        int type = src.getType() == BufferedImage.TYPE_BYTE_GRAY ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_INT_RGB;
        BufferedImage out = new BufferedImage(w, h, type);
        Graphics2D g2 = out.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.drawImage(src, 0, 0, w, h, null);
        g2.dispose();
        return out;
    }

    private BufferedImage capImageSize(BufferedImage src, int maxSide) {
        int w = src.getWidth();
        int h = src.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxSide || maxSide <= 0) return src;
        double factor = (double) maxSide / (double) longest;
        return scaleImage(src, factor);
    }

    @SuppressWarnings("unchecked")
    private void normalizeGstinField(Map<String, Object> structured, String section, String label, UUID runId, int stageOrder, List<CheckResult> checks) {
        Object secObj = structured.get(section);
        if (!(secObj instanceof Map)) return;
        Map<String, Object> sec = (Map<String, Object>) secObj;
        Object rawObj = sec.get("gstin");
        String raw = rawObj == null ? null : String.valueOf(rawObj).trim();
        if (raw == null || raw.isBlank() || "null".equalsIgnoreCase(raw)) return;
        String normalized = normalizeGstin(raw);
        if (normalized == null) return;
        boolean changed = !normalized.equals(raw.replaceAll("\\s", "").toUpperCase());
        if (changed) {
            sec.put("gstin", normalized);
            logStage(runId, stageOrder, "GSTIN_NORMALIZE", "WARN", "Normalized " + label + " (safe Z fix)", Map.of("field", label, "raw", raw, "normalized", normalized));
        } else {
            // keep normalized form (trim/upper)
            sec.put("gstin", normalized);
        }
        if (!GSTIN_PATTERN.matcher(normalized).matches()) {
            // do not guess; mark unreadable/invalid and do not use garbage GSTIN for matching
            sec.put("gstinValid", false);
            sec.put("gstinRaw", raw);
            sec.put("gstin", null);
            checks.add(CheckResult.builder().category("CONTENT").checkCode("GSTIN_UNREADABLE")
                    .result("FAIL").failureOutcome("HOLD").confidence(BigDecimal.valueOf(90))
                    .message(label + " is invalid/unreadable after normalization: " + normalized)
                    .evidenceJson(Map.of("field", label, "raw", raw, "normalized", normalized)).build());
            logStage(runId, stageOrder, "GSTIN_VALIDATE", "WARN", label + " invalid after normalization", Map.of("field", label, "raw", raw, "normalized", normalized));
        } else {
            sec.put("gstinValid", true);
            sec.put("gstin", normalized);
        }
    }

    private String extractJson(String s) {
        if (s == null) return "{}";
        int a = s.indexOf('{'); int b = s.lastIndexOf('}');
        if (a >= 0 && b > a) return s.substring(a, b + 1);
        return s.trim();
    }

    private Map<String, Object> emptyExtraction(ExtractionResult extraction) {
        Map<String, Object> m = new HashMap<>();
        m.put("documentType", "OTHER");
        Map<String, Object> vendor = new HashMap<>(); vendor.put("name",""); vendor.put("gstin",""); vendor.put("email","");
        Map<String, Object> invoice = new HashMap<>(); invoice.put("number",""); invoice.put("date", null); invoice.put("currency", defaultCurrency); invoice.put("poReferences", List.of());
        Map<String, Object> billed = new HashMap<>(); billed.put("name",""); billed.put("gstin","");
        Map<String, Object> amounts = new HashMap<>(); amounts.put("subtotal", 0); amounts.put("tax", 0); amounts.put("total", 0);
        Map<String, Object> bank = new HashMap<>(); bank.put("accountLast4",""); bank.put("ifsc","");
        m.put("vendor", vendor);
        m.put("invoice", invoice);
        m.put("billedTo", billed);
        m.put("amounts", amounts);
        m.put("lineItems", List.of());
        m.put("bankDetails", bank);
        m.put("warnings", List.of("No readable text extracted; no values generated."));
        return m;
    }

    private Map<String, Object> fallbackParse(String text) {
        Map<String, Object> m = new HashMap<>();
        m.put("documentType", text.toLowerCase().contains("invoice") ? "INVOICE" : "OTHER");
        Map<String, Object> vendor = new HashMap<>();
        vendor.put("name", find(text, "Vendor:?\\s*(.*)"));
        vendor.put("gstin", find(text, "GSTIN:?\\s*([A-Z0-9]+)"));
        m.put("vendor", vendor);
        Map<String, Object> invoice = new HashMap<>();
        invoice.put("number", find(text, "Invoice No:?\\s*(.*)"));
        invoice.put("date", null);
        invoice.put("currency", "INR");
        String poRef = find(text, "PO Reference:?\\s*(.*)");
        invoice.put("poReferences", poRef == null ? List.of() : List.of(poRef));
        m.put("invoice", invoice);
        Map<String, Object> billed = new HashMap<>();
        billed.put("name", find(text, "Bill To:?\\s*(.*)"));
        m.put("billedTo", billed);
        Map<String, Object> amounts = new HashMap<>();
        amounts.put("subtotal", 0);
        amounts.put("tax", 0);
        amounts.put("total", parseNumber(find(text, "TOTAL:?\\s*([0-9,]+\\.?[0-9]*)")));
        m.put("amounts", amounts);
        m.put("lineItems", List.of());
        Map<String, Object> bank = new HashMap<>();
        bank.put("accountLast4", "");
        bank.put("ifsc", "");
        m.put("bankDetails", bank);
        m.put("warnings", List.of("Fallback parser used"));
        return m;
    }

    private String find(String text, String regex) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE).matcher(text);
            if (m.find()) return m.group(1).trim();
        } catch (Exception ignored) {}
        return null;
    }
    private double parseNumber(String s) {
        if (s == null) return 0;
        try { return Double.parseDouble(s.replace(",", "").trim()); } catch (Exception e) { return 0; }
    }

    private ExtractedInvoice persistExtracted(InvoiceRun run, InvoiceFile file, Map<String,Object> s, double confidence) {
        Map vendor = asMap(s.get("vendor"));
        Map invoice = asMap(s.get("invoice"));
        Map billed = asMap(s.get("billedTo"));
        Map amounts = asMap(s.get("amounts"));
        String invNo = str(invoice.get("number"));
        String normalized = normalizeInvoiceNumber(invNo);
        LocalDate date = parseDate(str(invoice.get("date")));
        List<String> poRefs = asStringList(invoice.get("poReferences"));
        String poRaw = poRefs.isEmpty() ? null : String.join(", ", poRefs.stream().filter(x -> x != null && !x.isBlank()).toList());
        String gstin = str(vendor.get("gstin"));
        Vendor matchedVendor = matchVendor(str(vendor.get("name")), gstin);

        ExtractedInvoice ex = ExtractedInvoice.builder()
                .runId(run.getId())
                .invoiceFileId(file.getId())
                .matchedVendorId(matchedVendor != null ? matchedVendor.getId() : null)
                .documentType(strOr(s.get("documentType"), "INVOICE"))
                .invoiceNumberRaw(invNo)
                .invoiceNumberNormalized(normalized)
                .invoiceDate(date)
                .poNumberRaw(poRaw)
                .currency(strOr(invoice.get("currency"), defaultCurrency))
                .subtotalAmount(toBd(amounts.get("subtotal")))
                .taxAmount(toBd(amounts.get("tax")))
                .totalAmount(toBd(amounts.get("total")))
                .gstin(gstin)
                .billedCompanyName(str(billed.get("name")))
                .bankAccountLast4(str(asMap(s.get("bankDetails")).get("accountLast4")))
                .extractionConfidence(BigDecimal.valueOf(confidence))
                .rawExtractionJson(s)
                .normalizedJson(new HashMap<>(s))
                .build();
        return extractedRepo.save(ex);
    }

    private List<CheckResult> runChecks(ExtractedInvoice ex, ExtractionResult extraction, InvoiceFile file, UUID runId, int stageOrder) {
        List<CheckResult> checks = new ArrayList<>(extraction.checks());

        // Vendor-upload ownership: a vendor user can only submit invoices for their own vendor.
        if (file != null && file.getVendorId() != null) {
            if (ex.getMatchedVendorId() == null || !file.getVendorId().equals(ex.getMatchedVendorId())) {
                String matched = ex.getMatchedVendorId() == null ? "NO_MATCH" : ex.getMatchedVendorId().toString();
                checks.add(fail("VENDOR", "VENDOR_OWNERSHIP_MISMATCH", "REJECT", 100,
                        "Uploaded by a vendor account, but invoice/vendor does not match the logged-in vendor profile",
                        Map.of("uploaderVendorId", file.getVendorId().toString(), "matchedVendorId", matched,
                                "extractedVendorGstin", nv(ex.getGstin()), "extractedVendorName", nv(ex.getBilledCompanyName()))));
            } else {
                checks.add(pass("VENDOR", "VENDOR_OWNERSHIP_MATCH", "Uploaded vendor matches invoice vendor"));
            }
        }
        // document type
        if (!"INVOICE".equalsIgnoreCase(ex.getDocumentType())) {
            checks.add(fail("DOCUMENT","NOT_PAYABLE_DOCUMENT","REJECT",100,"Document type is " + ex.getDocumentType() + ", not a payable invoice", Map.of("documentType", ex.getDocumentType())));
        } else {
            checks.add(pass("DOCUMENT","DOCUMENT_TYPE","Document classified as invoice"));
        }

        // Multi-invoice PDFs: handled as one extraction for now; do not block solely for multiple invoice numbers.

        // missing fields
        List<String> missing = new ArrayList<>();
        if (isBlank(ex.getInvoiceNumberRaw())) missing.add("invoiceNumber");
        if (ex.getInvoiceDate() == null) missing.add("invoiceDate");
        if (ex.getTotalAmount() == null || ex.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) missing.add("totalAmount");
        if (!missing.isEmpty()) {
            checks.add(fail("CONTENT","MISSING_CRITICAL_FIELDS","HOLD",100,"Missing critical fields: " + String.join(", ", missing), Map.of("missing", missing)));
        } else {
            checks.add(pass("CONTENT","REQUIRED_FIELDS","Required fields present"));
        }

        // arithmetic (deterministic tool/check)
        if (ex.getSubtotalAmount() != null && ex.getTaxAmount() != null && ex.getTotalAmount() != null) {
            BigDecimal calc = ex.getSubtotalAmount().add(ex.getTaxAmount());
            BigDecimal diff = calc.subtract(ex.getTotalAmount()).abs();
            if (diff.compareTo(new BigDecimal("1.00")) > 0) {
                checks.add(fail("CONTENT","ARITHMETIC_MISMATCH","HOLD",90,
                        "Subtotal + tax does not match total (subtotal=" + ex.getSubtotalAmount() + " + tax=" + ex.getTaxAmount() + " = " + calc + ", but extracted total=" + ex.getTotalAmount() + ", diff=" + diff + ")",
                        Map.of("subtotal", ex.getSubtotalAmount(), "tax", ex.getTaxAmount(), "total", ex.getTotalAmount(), "calculatedTotal", calc, "difference", diff)));
            } else {
                checks.add(pass("CONTENT","ARITHMETIC","Arithmetic matches (subtotal+tax=" + calc + ", total=" + ex.getTotalAmount() + ")"));
            }
        } else {
            checks.add(fail("CONTENT","AMOUNT_BREAKDOWN_MISSING","REVIEW",80,"Subtotal/tax breakdown missing; cannot fully verify arithmetic", Map.of("subtotal", String.valueOf(ex.getSubtotalAmount()), "tax", String.valueOf(ex.getTaxAmount()), "total", String.valueOf(ex.getTotalAmount()))));
        }

        // billed company
        if (!isBlank(ex.getBilledCompanyName())) {
            String billedNorm = normalizeName(ex.getBilledCompanyName());
            String expectedNorm = normalizeName(companyName);
            String billedCompact = billedNorm.replace(" ", "");
            String expectedCompact = expectedNorm.replace(" ", "");
            boolean nameMatch = billedNorm.contains(expectedNorm) || expectedNorm.contains(billedNorm)
                    || billedCompact.contains(expectedCompact) || expectedCompact.contains(billedCompact);
            if (nameMatch) {
                checks.add(pass("CONTENT","BILLED_COMPANY","Billed company matches"));
            } else {
                checks.add(fail("CONTENT","WRONG_BILLED_COMPANY","REJECT",95,"Invoice billed to different company: " + ex.getBilledCompanyName(), Map.of("billedTo", ex.getBilledCompanyName(), "expected", companyName)));
            }
        } else {
            checks.add(fail("CONTENT","BILLED_COMPANY_MISSING","REVIEW",90,"Billed-to company name is missing; cannot confirm invoice is for " + companyName, Map.of("expected", companyName)));
        }

        // old/future date
        if (ex.getInvoiceDate() != null) {
            if (ex.getInvoiceDate().isAfter(LocalDate.now().plusDays(1))) {
                checks.add(fail("CONTENT","FUTURE_DATED","REVIEW",95,"Invoice date is in the future", Map.of("invoiceDate", ex.getInvoiceDate().toString())));
            } else if (ex.getInvoiceDate().isBefore(LocalDate.now().minusDays(maxAgeDays))) {
                checks.add(fail("CONTENT","VERY_OLD_INVOICE","REVIEW",95,"Invoice is older than " + maxAgeDays + " days", Map.of("invoiceDate", ex.getInvoiceDate().toString(), "maxAgeDays", maxAgeDays)));
            } else {
                checks.add(pass("CONTENT","INVOICE_DATE","Invoice date is within acceptable range"));
            }
        }

        // vendor checks
        Vendor vendor = ex.getMatchedVendorId() == null ? null : vendorRepo.findById(ex.getMatchedVendorId()).orElse(null);
        Vendor gstinVendor = (ex.getGstin() == null || ex.getGstin().isBlank()) ? null : vendorRepo.findByGstin(ex.getGstin().trim()).orElse(null);
        String vendorName = null;
        try {
            Map vmap = asMap(asMap(ex.getRawExtractionJson()).get("vendor"));
            vendorName = str(vmap.get("name"));
        } catch (Exception ignored) {}
        Vendor nameVendor = null;
        if (vendorName != null && !vendorName.isBlank()) {
            String n = normalizeName(vendorName);
            String nc = n.replace(" ", "");
            for (Vendor v : vendorRepo.findAll()) {
                String vn = normalizeName(v.getLegalName());
                String vc = vn.replace(" ", "");
                if (!vn.isBlank() && (vn.equals(n) || vn.contains(n) || n.contains(vn)
                        || (!vc.isBlank() && (vc.equals(nc) || vc.contains(nc) || nc.contains(vc))))) { nameVendor = v; break; }
            }
        }

        boolean hasGstin = ex.getGstin() != null && !ex.getGstin().isBlank();
        boolean hasName = vendorName != null && !vendorName.isBlank();

        if (gstinVendor == null && nameVendor == null) {
            checks.add(fail("VENDOR","VENDOR_NOT_FOUND","REJECT",95,"Vendor not found in approved vendor master (GSTIN/name not matched)", Map.of("gstin", nv(ex.getGstin()), "vendorName", nv(vendorName))));
            vendor = null;
        } else if (gstinVendor != null && nameVendor != null && !gstinVendor.getId().equals(nameVendor.getId())) {
            checks.add(fail("VENDOR","VENDOR_GSTIN_NAME_MISMATCH","REVIEW",95,"Vendor GSTIN and vendor name match different vendors", Map.of("gstinVendor", gstinVendor.getLegalName(), "nameVendor", nameVendor.getLegalName(), "gstin", nv(ex.getGstin()), "vendorName", nv(vendorName))));
            vendor = gstinVendor;
        } else if (gstinVendor != null && nameVendor == null && hasName) {
            checks.add(fail("VENDOR","VENDOR_NAME_MISMATCH","REVIEW",90,"GSTIN matched but vendor name did not match", Map.of("gstinVendor", gstinVendor.getLegalName(), "vendorName", nv(vendorName))));
            vendor = gstinVendor;
        } else if (gstinVendor == null && nameVendor != null && hasGstin) {
            checks.add(fail("VENDOR","VENDOR_GSTIN_MISMATCH","REVIEW",90,"Vendor name matched but GSTIN did not match", Map.of("nameVendor", nameVendor.getLegalName(), "gstin", nv(ex.getGstin()))));
            vendor = nameVendor;
        } else {
            vendor = gstinVendor != null ? gstinVendor : nameVendor;
            if ("BLOCKED".equalsIgnoreCase(vendor.getStatus())) {
                checks.add(fail("VENDOR","BLOCKED_VENDOR","REJECT",100,"Vendor is blocked: " + vendor.getLegalName(), Map.of("vendor", vendor.getLegalName())));
            } else if (!"APPROVED".equalsIgnoreCase(vendor.getStatus())) {
                checks.add(fail("VENDOR","VENDOR_NOT_APPROVED","REVIEW",90,"Vendor is not approved: " + vendor.getStatus(), Map.of("status", vendor.getStatus())));
            } else {
                checks.add(pass("VENDOR","VENDOR_MATCHED_APPROVED","Vendor matched and approved: " + vendor.getLegalName()));
            }
        }
        ex.setMatchedVendorId(vendor != null ? vendor.getId() : null);

        // Bank details verification (compare with vendor master)
        checkBankDetails(ex, vendor, checks);

        // PO matching
        PoResolution poRes = resolvePos(ex.getPoNumberRaw(), vendor);
        List<PurchaseOrder> matchedPos = poRes.matched();
        if (!poRes.missing().isEmpty()) {
            checks.add(fail("PO","PO_REFERENCE_NOT_FOUND","REVIEW",95,"Some PO references were not found: " + poRes.missing(), Map.of("poNumberRaw", nv(ex.getPoNumberRaw()), "missing", poRes.missing())));
        }
        if (matchedPos.isEmpty()) {
            checks.add(fail("PO","NO_PO_MATCH","REVIEW",85,"No PO reference matched or provided; manual PO selection needed", Map.of("poNumberRaw", nv(ex.getPoNumberRaw()))));
        } else {
            checks.add(pass("PO","PO_MATCH_FOUND","Matched PO(s): " + matchedPos.stream().map(PurchaseOrder::getPoNumber).toList()));
            for (PurchaseOrder po : matchedPos) {
                if (!"OPEN".equalsIgnoreCase(po.getStatus())) {
                    checks.add(fail("PO","PO_NOT_OPEN","REVIEW",95,"PO is not open: " + po.getPoNumber() + " (" + po.getStatus() + ")", Map.of("po", po.getPoNumber(), "status", po.getStatus())));
                }
                if (vendor != null && !po.getVendorId().equals(vendor.getId())) {
                    checks.add(fail("PO","PO_VENDOR_MISMATCH","REVIEW",95,"PO belongs to different vendor: " + po.getPoNumber(), Map.of("po", po.getPoNumber())));
                }
                if (ex.getCurrency() != null && po.getCurrency() != null && !ex.getCurrency().equalsIgnoreCase(po.getCurrency())) {
                    checks.add(fail("PO","CURRENCY_MISMATCH","REVIEW",95,"Currency differs from PO", Map.of("invoiceCurrency", ex.getCurrency(), "poCurrency", po.getCurrency(), "po", po.getPoNumber())));
                }
            }
            // amount check: compare against PO remaining (not PO total) so partial invoices are allowed.
            // Tolerance is +2% of PO total or ₹1000, whichever is LOWER (₹1000 cap) on OVERAGE only. No negative tolerance penalty.
            if (ex.getTotalAmount() != null) {
                BigDecimal poTotal = matchedPos.stream().map(PurchaseOrder::getTotalAmount).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal remaining = matchedPos.stream().map(PurchaseOrder::getAmountRemaining).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal overage = ex.getTotalAmount().subtract(remaining);
                BigDecimal pctAllowed = poTotal.multiply(BigDecimal.valueOf(tolerancePercent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                BigDecimal allowedOver = pctAllowed.min(BigDecimal.valueOf(toleranceAbsolute));

                if (overage.compareTo(BigDecimal.ZERO) <= 0) {
                    checks.add(pass("AMOUNT","WITHIN_TOLERANCE","Invoice within PO remaining (underrun allowed, no negative tolerance). overage=" + overage + ", remaining=" + remaining));
                    checks.add(pass("AMOUNT","PO_REMAINING_WITHIN_LIMIT","Invoice total is within PO remaining amount (" + ex.getTotalAmount() + " <= " + remaining + ")"));
                } else if (overage.compareTo(allowedOver) <= 0) {
                    checks.add(pass("AMOUNT","WITHIN_TOLERANCE","Invoice exceeds remaining but within +tolerance. overage=" + overage + ", allowedOver=+" + allowedOver + " (+" + tolerancePercent + "% of PO or ₹" + toleranceAbsolute + " whichever lower, ₹1000 cap)"));
                    checks.add(pass("AMOUNT","PO_REMAINING_WITHIN_LIMIT","Invoice total within +tolerance of PO remaining (" + ex.getTotalAmount() + " <= " + remaining + " + " + allowedOver + ")"));
                } else {
                    checks.add(fail("AMOUNT","PO_REMAINING_EXCEEDED","REJECT",100,
                            "Invoice total exceeds PO remaining beyond +tolerance",
                            Map.of("invoiceTotal", ex.getTotalAmount(), "poTotal", poTotal, "poRemaining", remaining,
                                    "overage", overage, "allowedOver", allowedOver,
                                    "rule", "Allowed overage: +2% of PO total OR ₹1000 whichever lower (₹1000 cap). No negative tolerance.")));
                }
            }
        }

        // duplicate checks (ignore rejected/failed prior runs so corrected invoices can be resubmitted)
        if (ex.getInvoiceNumberNormalized() != null && ex.getMatchedVendorId() != null) {
            List<ExtractedInvoice> same = extractedRepo.findByInvoiceNumberNormalized(ex.getInvoiceNumberNormalized()).stream()
                    .filter(i -> !i.getId().equals(ex.getId()))
                    .filter(i -> {
                        InvoiceRun r = runRepo.findById(i.getRunId()).orElse(null);
                        if (r == null) return false;
                        if ("FAILED".equalsIgnoreCase(r.getRunStatus())) return false;
                        String o = r.getFinalOutcome();
                        return o != null && !o.equalsIgnoreCase("REJECT"); // block on APPROVE/HOLD/REVIEW
                    })
                    .toList();
            for (ExtractedInvoice other : same) {
                InvoiceRun otherRun = runRepo.findById(other.getRunId()).orElse(null);
                String otherOutcome = otherRun == null ? null : otherRun.getFinalOutcome();
                boolean sameVendor = Objects.equals(other.getMatchedVendorId(), ex.getMatchedVendorId());
                boolean sameAmount = other.getTotalAmount() != null && ex.getTotalAmount() != null && other.getTotalAmount().compareTo(ex.getTotalAmount()) == 0;
                boolean sameDate = Objects.equals(other.getInvoiceDate(), ex.getInvoiceDate());
                Map<String,Object> ev = new java.util.LinkedHashMap<>();
                ev.put("existingInvoiceId", other.getId().toString());
                ev.put("existingRunId", other.getRunId().toString());
                ev.put("existingOutcome", otherOutcome == null ? "" : otherOutcome);
                if (sameVendor && sameAmount && sameDate) {
                    checks.add(fail("HISTORY","EXACT_DUPLICATE","REJECT",100,"Exact duplicate invoice detected (existing active run)", ev));
                } else if (sameVendor) {
                    checks.add(fail("HISTORY","POSSIBLE_DUPLICATE","REVIEW",85,"Possible duplicate/similar invoice number exists (existing active run)", ev));
                }
            }
            if (same.isEmpty()) checks.add(pass("HISTORY","DUPLICATE_CHECK","No active duplicate found"));
        }

        // confidence gate
        if (extraction.confidence() < confidenceThreshold) {
            // already added warning sometimes; ensure present
            boolean exists = checks.stream().anyMatch(c -> "LOW_OCR_CONFIDENCE".equals(c.getCheckCode()));
            if (!exists) checks.add(fail("DOCUMENT","LOW_CONFIDENCE","REVIEW", extraction.confidence(),"Extraction confidence below threshold", Map.of("confidence", extraction.confidence(), "threshold", confidenceThreshold)));
        }

        logStage(runId, stageOrder, "VALIDATION", "PASSED", "Validation checks completed", Map.of("checks", checks.size()));
        return checks;
    }

    private record PoResolution(List<PurchaseOrder> matched, List<String> missing) {}

    private PoResolution resolvePos(String poRaw, Vendor vendor) {
        if (poRaw == null || poRaw.isBlank()) {
            return new PoResolution(List.of(), List.of());
        }
        String[] parts = poRaw.split("[,;\\s]+");
        List<PurchaseOrder> out = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String part : parts) {
            String p = part.trim();
            if (p.isBlank()) continue;
            var found = poRepo.findByPoNumberIgnoreCase(p);
            if (found.isPresent()) out.add(found.get());
            else missing.add(p);
        }
        return new PoResolution(out, missing);
    }

    private void checkBankDetails(ExtractedInvoice ex, Vendor vendor, List<CheckResult> checks) {
        if (vendor == null) return;
        List<com.zamp.invoice.entity.VendorBankAccount> accounts = vendorBankAccountRepo.findByVendorIdAndActiveTrue(vendor.getId());
        Map<String, Object> bank = asMap(asMap(ex.getRawExtractionJson()).get("bankDetails"));
        String invIfsc = str(bank.get("ifsc"));
        String invLast4 = str(bank.get("accountLast4"));
        String invAcct = str(bank.get("accountNumber"));
        if ((invLast4 == null || invLast4.isBlank()) && invAcct != null && invAcct.length() >= 4) {
            invLast4 = invAcct.substring(invAcct.length() - 4);
        }
        boolean ifscProvided = invIfsc != null && !invIfsc.isBlank();
        boolean last4Provided = invLast4 != null && !invLast4.isBlank();
        boolean hasAny = ifscProvided || last4Provided;

        if (accounts == null || accounts.isEmpty()) {
            checks.add(fail("VENDOR","BANK_MASTER_MISSING","REVIEW",80,
                    "No vendor bank master data configured; cannot verify bank details",
                    Map.of("vendor", vendor.getLegalName(), "invoiceIfsc", nv(invIfsc), "invoiceAccountLast4", nv(invLast4))));
            return;
        }

        if (!hasAny) {
            checks.add(fail("VENDOR","BANK_DETAILS_MISSING","REVIEW",80,
                    "Invoice bank details missing; cannot verify against vendor master",
                    Map.of("vendor", vendor.getLegalName())));
            return;
        }

        boolean ifscMatch = false;
        boolean last4Match = false;
        for (com.zamp.invoice.entity.VendorBankAccount a : accounts) {
            if (ifscProvided && a.getIfsc() != null && a.getIfsc().equalsIgnoreCase(invIfsc.trim())) ifscMatch = true;
            if (last4Provided && a.getAccountNumberLast4() != null && a.getAccountNumberLast4().equals(invLast4.trim())) last4Match = true;
        }

        boolean mismatch = false;
        if (ifscProvided && !ifscMatch) mismatch = true;
        if (last4Provided && !last4Match) mismatch = true;

        if (mismatch) {
            checks.add(fail("VENDOR","BANK_DETAILS_MISMATCH","REVIEW",95,
                    "Invoice bank details do not match vendor master (IFSC/account mismatch)",
                    Map.of("invoiceIfsc", nv(invIfsc), "invoiceAccountLast4", nv(invLast4), "vendor", vendor.getLegalName())));
        } else {
            checks.add(pass("VENDOR","BANK_DETAILS_MATCHED","Bank details match vendor master"));
        }
    }

    private DecisionOutcome decide(List<CheckResult> checks) {
        boolean hasRemainingWithin = checks.stream().anyMatch(c -> "PO_REMAINING_WITHIN_LIMIT".equals(c.getCheckCode()) && "PASS".equals(c.getResult()));
        boolean hasRemainingExceeded = checks.stream().anyMatch(c -> "PO_REMAINING_EXCEEDED".equals(c.getCheckCode()));
        if (hasRemainingExceeded) return DecisionOutcome.REJECT;
        if (hasRemainingWithin) {
            boolean hasOtherFailures = checks.stream().anyMatch(c ->
                    !"PASS".equals(c.getResult()) && !"PO_REMAINING_WITHIN_LIMIT".equals(c.getCheckCode()));
            if (!hasOtherFailures) return DecisionOutcome.APPROVE;
            // fall through to severity-based decision when other checks fail
        }

        DecisionOutcome worst = DecisionOutcome.APPROVE;
        for (CheckResult c : checks) {
            if ("PASS".equals(c.getResult()) || c.getFailureOutcome() == null) continue;
            DecisionOutcome o = DecisionOutcome.valueOf(c.getFailureOutcome());
            if (o.severity() > worst.severity()) worst = o;
        }
        return worst;
    }

    private String buildExplanation(ExtractedInvoice ex, List<CheckResult> checks, DecisionOutcome outcome) {
        long fails = checks.stream().filter(c -> !"PASS".equals(c.getResult())).count();
        return "Outcome: " + outcome + ". Invoice " + nv(ex.getInvoiceNumberRaw()) +
                " (vendor=" + nv(ex.getGstin()) + ", total=" + ex.getTotalAmount() + ", po=" + nv(ex.getPoNumberRaw()) + "). " +
                "Checks: " + checks.size() + ", issues: " + fails + ". " +
                (fails == 0 ? "All checks passed." : "Issues: " + checks.stream().filter(c -> !"PASS".equals(c.getResult())).map(CheckResult::getCheckCode).toList());
    }

    private String nextAction(DecisionOutcome outcome, List<CheckResult> checks) {
        return switch (outcome) {
            case APPROVE -> "No action needed. Ready for payment processing.";
            case HOLD -> "Request missing/corrected information from vendor and reprocess.";
            case REVIEW -> "AP employee should review flagged checks and supporting evidence.";
            case REJECT -> "Do not pay. Notify vendor with reason.";
        };
    }

    private void logStage(UUID runId, int order, String name, String status, String message, Map<String,Object> details) {
        stageRepo.save(RunStageLog.builder().runId(runId).stageOrder(order).stageName(name).status(status).message(message).detailsJson(details).startedAt(OffsetDateTime.now()).endedAt(OffsetDateTime.now()).build());
    }

    @Transactional
    public Map<String, Object> applyReviewAction(UUID runId, String action, String comment, com.zamp.invoice.entity.User user) {
        if (action == null || action.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "Action is required");
        String normalized = action.trim().toUpperCase();
        if (!List.of("APPROVE","REJECT","HOLD").contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Action must be APPROVE, REJECT, or HOLD");
        }
        InvoiceRun run = runRepo.findById(runId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Run not found"));
        ExtractedInvoice ex = extractedRepo.findByRunId(runId).stream().findFirst().orElse(null);

        reviewActionRepo.save(com.zamp.invoice.entity.ReviewAction.builder()
                .runId(runId)
                .extractedInvoiceId(ex != null ? ex.getId() : null)
                .actionByUserId(user.getId())
                .action(normalized)
                .comment(comment)
                .build());

        String prev = run.getFinalOutcome();

        run.setFinalOutcome(normalized);
        run.setRunStatus("COMPLETED");
        run.setCompletedAt(OffsetDateTime.now());
        runRepo.save(run);

        Decision decision = decisionRepo.findByRunId(runId).orElse(null);
        if (decision != null) {
            decision.setOutcome(normalized);
            decision.setDecisiveReason("Manual review action by " + user.getName() + ": " + normalized + (comment != null && !comment.isBlank() ? " (" + comment + ")" : ""));
            decision.setExplanationSummary("Human reviewer (" + user.getRole() + ") set outcome to " + normalized + ". Previous outcome: " + (prev == null ? "N/A" : prev) + ".");
            decision.setNextAction(switch (normalized) {
                case "APPROVE" -> "Approved by reviewer. Ready for payment processing.";
                case "REJECT" -> "Rejected by reviewer. Do not pay.";
                case "HOLD" -> "On hold by reviewer. Request more info or wait.";
                default -> "Review required.";
            });
            decisionRepo.save(decision);
        }

        if ("APPROVE".equals(normalized) && !"APPROVE".equals(prev) && ex != null) {
            applyPoUpdates(ex);
            logStage(runId, 99, "MANUAL_REVIEW", "PASSED", "Manually approved by " + user.getName() + ". PO balances updated.", Map.of("action", normalized));
        } else if (!"APPROVE".equals(normalized) && "APPROVE".equals(prev) && ex != null) {
            reversePoUpdates(ex);
            logStage(runId, 99, "MANUAL_REVIEW", "PASSED", "Manual review action: " + normalized + " by " + user.getName() + ". PO balances reversed.", Map.of("action", normalized, "comment", comment == null ? "" : comment));
        } else {
            logStage(runId, 99, "MANUAL_REVIEW", "PASSED", "Manual review action: " + normalized + " by " + user.getName(), Map.of("action", normalized, "comment", comment == null ? "" : comment));
        }

        return Map.of("runId", runId, "outcome", normalized, "status", run.getRunStatus());
    }

    @SuppressWarnings("unchecked")
    private void applyPoUpdates(ExtractedInvoice ex) {
        if (ex.getTotalAmount() == null) return;
        Map<String, Object> norm = ex.getNormalizedJson() == null ? new HashMap<>() : new HashMap<>(ex.getNormalizedJson());
        if (norm.get("poAllocations") instanceof List<?> existing && !existing.isEmpty()) {
            return; // idempotent
        }
        Vendor vendor = ex.getMatchedVendorId() == null ? null : vendorRepo.findById(ex.getMatchedVendorId()).orElse(null);
        List<PurchaseOrder> matchedPos = resolvePos(ex.getPoNumberRaw(), vendor).matched();
        if (matchedPos.isEmpty()) return;

        List<Map<String, Object>> allocations = new ArrayList<>();
        BigDecimal remainingInvoice = ex.getTotalAmount();
        for (PurchaseOrder matched : matchedPos) {
            if (remainingInvoice.compareTo(BigDecimal.ZERO) <= 0) break;
            PurchaseOrder po = poRepo.findByIdForUpdate(matched.getId()).orElse(matched);
            BigDecimal poRemaining = po.getAmountRemaining() == null ? po.getTotalAmount() : po.getAmountRemaining();
            BigDecimal poBilled = po.getAmountBilled() == null ? BigDecimal.ZERO : po.getAmountBilled();
            if (poRemaining == null) poRemaining = BigDecimal.ZERO;
            BigDecimal alloc = remainingInvoice.min(poRemaining);
            if (alloc.compareTo(BigDecimal.ZERO) <= 0 && matchedPos.size() == 1) {
                alloc = remainingInvoice; // within-tolerance overage case
            }
            po.setAmountBilled(poBilled.add(alloc));
            po.setAmountRemaining(poRemaining.subtract(alloc).max(BigDecimal.ZERO));
            if (po.getAmountRemaining().compareTo(new BigDecimal("100")) < 0) {
                po.setStatus("CLOSED");
            } else {
                po.setStatus("OPEN");
            }
            poRepo.save(po);
            allocations.add(Map.of("poId", po.getId().toString(), "poNumber", po.getPoNumber(), "amount", alloc));
            remainingInvoice = remainingInvoice.subtract(alloc);
        }
        norm.put("poAllocations", allocations);
        ex.setNormalizedJson(norm);
        extractedRepo.save(ex);
    }

    @SuppressWarnings("unchecked")
    private void reversePoUpdates(ExtractedInvoice ex) {
        Map<String, Object> norm = ex.getNormalizedJson() == null ? new HashMap<>() : new HashMap<>(ex.getNormalizedJson());
        Object allocObj = norm.get("poAllocations");
        if (allocObj instanceof List<?> allocs && !allocs.isEmpty()) {
            for (Object o : allocs) {
                if (!(o instanceof Map<?, ?> m)) continue;
                Object poIdObj = m.get("poId");
                Object amtObj = m.get("amount");
                if (poIdObj == null || amtObj == null) continue;
                UUID poId;
                try { poId = UUID.fromString(String.valueOf(poIdObj)); } catch (Exception e) { continue; }
                BigDecimal alloc = toBd(amtObj);
                if (alloc == null || alloc.compareTo(BigDecimal.ZERO) <= 0) continue;
                PurchaseOrder po = poRepo.findByIdForUpdate(poId).orElse(null);
                if (po == null) continue;
                BigDecimal poRemaining = po.getAmountRemaining() == null ? BigDecimal.ZERO : po.getAmountRemaining();
                BigDecimal poBilled = po.getAmountBilled() == null ? BigDecimal.ZERO : po.getAmountBilled();
                po.setAmountBilled(poBilled.subtract(alloc).max(BigDecimal.ZERO));
                po.setAmountRemaining(poRemaining.add(alloc));
                if (po.getTotalAmount() != null && po.getAmountRemaining().compareTo(po.getTotalAmount()) > 0) {
                    po.setAmountRemaining(po.getTotalAmount());
                }
                if (po.getAmountRemaining().compareTo(new BigDecimal("100")) < 0) po.setStatus("CLOSED");
                else po.setStatus("OPEN");
                poRepo.save(po);
            }
            norm.remove("poAllocations");
            ex.setNormalizedJson(norm);
            extractedRepo.save(ex);
            return;
        }

        // Fallback for legacy runs without stored allocations.
        if (ex.getTotalAmount() == null) return;
        Vendor vendor = ex.getMatchedVendorId() == null ? null : vendorRepo.findById(ex.getMatchedVendorId()).orElse(null);
        List<PurchaseOrder> matchedPos = resolvePos(ex.getPoNumberRaw(), vendor).matched();
        if (matchedPos.isEmpty()) return;
        BigDecimal remainingInvoice = ex.getTotalAmount();
        for (PurchaseOrder po : matchedPos) {
            if (remainingInvoice.compareTo(BigDecimal.ZERO) <= 0) break;
            BigDecimal poRemaining = po.getAmountRemaining() == null ? BigDecimal.ZERO : po.getAmountRemaining();
            BigDecimal poBilled = po.getAmountBilled() == null ? BigDecimal.ZERO : po.getAmountBilled();
            BigDecimal alloc = remainingInvoice.min(poBilled);
            if (alloc.compareTo(BigDecimal.ZERO) <= 0 && matchedPos.size() == 1) {
                alloc = remainingInvoice.min(poBilled.max(remainingInvoice));
            }
            po.setAmountBilled(poBilled.subtract(alloc).max(BigDecimal.ZERO));
            po.setAmountRemaining(poRemaining.add(alloc));
            if (po.getTotalAmount() != null && po.getAmountRemaining().compareTo(po.getTotalAmount()) > 0) {
                po.setAmountRemaining(po.getTotalAmount());
            }
            if (po.getAmountRemaining().compareTo(new BigDecimal("100")) < 0) po.setStatus("CLOSED");
            else po.setStatus("OPEN");
            poRepo.save(po);
            remainingInvoice = remainingInvoice.subtract(alloc);
        }
    }

    private CheckResult pass(String cat, String code, String msg) { return CheckResult.builder().category(cat).checkCode(code).result("PASS").message(msg).evidenceJson(Map.of()).build(); }
    private CheckResult fail(String cat, String code, String outcome, double confidence, String msg, Map<String,Object> evidence) {
        return CheckResult.builder().category(cat).checkCode(code).result("FAIL").failureOutcome(outcome).confidence(BigDecimal.valueOf(confidence)).message(msg).evidenceJson(evidence).build();
    }

    private Map<String,Object> checkToMap(CheckResult c) {
        Map<String,Object> m = new HashMap<>(); m.put("category",c.getCategory()); m.put("checkCode",c.getCheckCode()); m.put("result",c.getResult()); m.put("failureOutcome",c.getFailureOutcome()); m.put("message",c.getMessage()); m.put("evidence",c.getEvidenceJson()); return m;
    }

    private Vendor matchVendor(String name, String gstin) {
        if (gstin != null && !gstin.isBlank()) {
            Optional<Vendor> byGstin = vendorRepo.findByGstin(gstin.trim());
            if (byGstin.isPresent()) return byGstin.get();
        }
        if (name == null || name.isBlank()) return null;
        String n = normalizeName(name);
        String nc = n.replace(" ", "");
        for (Vendor v : vendorRepo.findAll()) {
            String vn = normalizeName(v.getLegalName());
            String vc = vn.replace(" ", "");
            if (!vn.isBlank() && (vn.equals(n) || vn.contains(n) || n.contains(vn)
                    || (!vc.isBlank() && (vc.equals(nc) || vc.contains(nc) || nc.contains(vc))))) return v;
        }
        return null;
    }

    private String normalizeName(String s) { return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+"," ").trim(); }

    static String normalizeInvoiceNumber(String s) {
        if (s == null) return null;
        String cleaned = s.trim().toUpperCase().replaceAll("[^A-Z0-9]", "");
        if (cleaned.isBlank()) return null;
        StringBuilder out = new StringBuilder();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([A-Z]+|\\d+)").matcher(cleaned);
        while (m.find()) {
            String part = m.group(1);
            if (part.matches("\\d+")) {
                out.append(part.replaceFirst("^0+(?!$)", ""));
            } else {
                out.append(part);
            }
        }
        return out.length() == 0 ? cleaned : out.toString();
    }
    private boolean isBlank(String s) { return s == null || s.isBlank(); }
    private String nv(String s) { return s == null ? "" : s; }
    private String str(Object o) { return o == null ? null : String.valueOf(o); }
    private String strOr(Object o, String def) { String s = str(o); return (s == null || s.isBlank() || "null".equals(s)) ? def : s; }
    @SuppressWarnings("unchecked") private Map<String,Object> asMap(Object o) { return o instanceof Map ? (Map<String,Object>) o : Map.of(); }
    @SuppressWarnings("unchecked") private List<String> asStringList(Object o) {
        if (!(o instanceof List<?> l)) return List.of();
        List<String> out = new ArrayList<>();
        for (Object x : l) if (x != null && !String.valueOf(x).isBlank() && !"null".equals(String.valueOf(x))) out.add(String.valueOf(x));
        return out;
    }
    private BigDecimal toBd(Object o) {
        if (o == null) return null;
        try { return new BigDecimal(String.valueOf(o).replace(",", "")).setScale(2, RoundingMode.HALF_UP); } catch (Exception e) { return null; }
    }
    private LocalDate parseDate(String s) {
        if (s == null || s.isBlank() || "null".equalsIgnoreCase(s)) return null;
        try { return LocalDate.parse(s.trim()); } catch (Exception ignored) {}
        for (String fmt : List.of("d/M/yyyy","dd/MM/yyyy","d-M-yyyy","dd-MM-yyyy","MM/dd/yyyy")) {
            try { return LocalDate.parse(s.trim(), java.time.format.DateTimeFormatter.ofPattern(fmt)); } catch (Exception ignored) {}
        }
        return null;
    }

    private String sha256(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
