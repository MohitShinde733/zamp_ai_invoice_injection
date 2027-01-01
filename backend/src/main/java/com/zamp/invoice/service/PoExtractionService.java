package com.zamp.invoice.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zamp.invoice.exception.ApiException;
import com.zamp.invoice.entity.PoLineItem;
import com.zamp.invoice.entity.PurchaseOrder;
import com.zamp.invoice.entity.Vendor;
import com.zamp.invoice.repository.PoLineItemRepository;
import com.zamp.invoice.repository.PurchaseOrderRepository;
import com.zamp.invoice.repository.VendorRepository;
import net.sourceforge.tess4j.Tesseract;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
public class PoExtractionService {
    private static final Logger log = LoggerFactory.getLogger(PoExtractionService.class);

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final VendorRepository vendorRepository;
    private final PurchaseOrderRepository poRepo;
    private final PoLineItemRepository lineRepo;

    public PoExtractionService(ChatClient.Builder builder, ObjectMapper objectMapper,
                               VendorRepository vendorRepository, PurchaseOrderRepository poRepo,
                               PoLineItemRepository lineRepo) {
        this.chatClient = builder.build();
        this.objectMapper = objectMapper;
        this.vendorRepository = vendorRepository;
        this.poRepo = poRepo;
        this.lineRepo = lineRepo;
    }

    public Map<String, Object> extractAndSave(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "PDF file is required");
        try {
            byte[] bytes = file.getBytes();
            String text = extractText(bytes);
            Map<String, Object> structured = structureWithAi(text);
            return saveFromStructured(structured, text);
        } catch (ApiException e) { throw e; }
        catch (Exception e) { throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to process PO PDF: " + e.getMessage()); }
    }

    public Map<String, Object> saveManual(Map<String, Object> body) {
        return saveFromStructured(body, null);
    }

    private String extractText(byte[] bytes) throws Exception {
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            String pdfText = new PDFTextStripper().getText(doc);
            if (pdfText != null && pdfText.trim().length() > 50) return pdfText;
            // OCR fallback
            try {
                Tesseract tesseract = new Tesseract();
                String dp = System.getenv("TESSDATA_PREFIX");
                if (dp != null && !dp.isBlank()) tesseract.setDatapath(dp);
                tesseract.setLanguage("eng");
                PDFRenderer renderer = new PDFRenderer(doc);
                StringBuilder ocr = new StringBuilder();
                for (int i = 0; i < doc.getNumberOfPages(); i++) {
                    BufferedImage img = renderer.renderImageWithDPI(i, 300);
                    ocr.append(tesseract.doOCR(img)).append("\n");
                }
                return ocr.toString();
            } catch (Throwable t) {
                return pdfText == null ? "" : pdfText;
            }
        }
    }

    private Map<String, Object> structureWithAi(String text) {
        String prompt = """
                Extract purchase order (PO) data from the text below.
                Return ONLY valid JSON (no markdown) with this schema:
                {
                  "poNumber": "",
                  "vendorName": "",
                  "vendorGstin": "",
                  "currency": "INR",
                  "totalAmount": 0,
                  "amountBilled": 0,
                  "amountRemaining": 0,
                  "status": "OPEN",
                  "issueDate": "YYYY-MM-DD or null",
                  "lineItems": [
                    {"lineNo":1,"description":"","quantityOrdered":0,"quantityReceived":0,"unitPrice":0,"taxRate":0,"lineAmount":0,"uom":"PCS"}
                  ],
                  "missingFields": [],
                  "warnings": []
                }
                If a value is missing/uncertain use null and include field name in missingFields. Do not invent values.
                TEXT:
                """ + (text == null ? "" : text);
        try {
            log.info("PO AI request prompt: {}", prompt);
            String response = chatClient.prompt().user(prompt).call().content();
            log.info("PO AI response: {}", response);
            String json = extractJson(response);
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("PO AI extraction failed, using fallback parser", e);
            Map<String, Object> fallback = new HashMap<>();
            fallback.put("poNumber", find(text, "PO\\s*(?:Number|No)?[:#]?\\s*([A-Z0-9-]+)"));
            fallback.put("vendorName", find(text, "Vendor:?\\s*(.*)"));
            fallback.put("currency", "INR");
            fallback.put("totalAmount", parseNumber(find(text, "Total:?\\s*([0-9,]+\\.?[0-9]*)")));
            fallback.put("status", "OPEN");
            fallback.put("lineItems", List.of());
            fallback.put("missingFields", List.of("poNumber","vendorName","totalAmount"));
            fallback.put("warnings", List.of("AI extraction failed; fallback parser used: " + e.getMessage()));
            return fallback;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> saveFromStructured(Map<String, Object> s, String rawText) {
        List<String> missing = new ArrayList<>();
        Object mf = s.get("missingFields");
        if (mf instanceof List<?> l) for (Object x : l) if (x != null) missing.add(String.valueOf(x));

        String poNumber = str(s.get("poNumber"));
        String vendorName = str(s.get("vendorName"));
        String vendorGstin = str(s.get("vendorGstin"));
        String currency = strOr(s.get("currency"), "INR");
        BigDecimal total = toBd(s.get("totalAmount"));
        BigDecimal billed = toBd(s.get("amountBilled"));
        BigDecimal remaining = toBd(s.get("amountRemaining"));
        String status = strOr(s.get("status"), "OPEN");
        LocalDate issueDate = parseDate(str(s.get("issueDate")));

        if (isBlank(poNumber)) missing.add("poNumber");
        if (isBlank(vendorName) && isBlank(vendorGstin)) missing.add("vendorName/vendorGstin");
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) missing.add("totalAmount");
        if (issueDate == null) missing.add("issueDate");

        Vendor vendor = null;
        if (!isBlank(vendorGstin)) vendor = vendorRepository.findByGstin(vendorGstin).orElse(null);
        if (vendor == null && !isBlank(vendorName)) {
            String n = normalize(vendorName);
            for (Vendor v : vendorRepository.findAll()) {
                String vn = normalize(v.getLegalName());
                if (!vn.isBlank() && (vn.equals(n) || vn.contains(n) || n.contains(vn))) { vendor = v; break; }
            }
        }
        if (vendor == null) missing.add("vendor (not matched)");

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("extracted", s);
        resp.put("missingFields", missing.stream().distinct().toList());
        resp.put("rawTextPreview", rawText == null ? null : rawText.substring(0, Math.min(rawText.length(), 1500)));

        if (!missing.isEmpty()) {
            resp.put("saved", false);
            resp.put("message", "PO not saved. Missing/invalid fields: " + String.join(", ", missing.stream().distinct().toList()));
            return resp;
        }

        if (poRepo.findByPoNumberIgnoreCase(poNumber).isPresent()) {
            resp.put("saved", false);
            resp.put("message", "PO not saved. PO number already exists: " + poNumber);
            resp.put("missingFields", List.of("poNumber (duplicate)"));
            return resp;
        }

        if (billed == null) billed = BigDecimal.ZERO;
        // AI sometimes returns 0 for unknown remaining; don't persist 0 when PO is open and nothing is billed.
        if (remaining == null
                || (remaining.compareTo(BigDecimal.ZERO) == 0 && "OPEN".equalsIgnoreCase(status) && billed.compareTo(BigDecimal.ZERO) == 0 && total.compareTo(BigDecimal.ZERO) > 0)
                || remaining.compareTo(BigDecimal.ZERO) < 0
                || remaining.compareTo(total) > 0) {
            remaining = total.subtract(billed);
        }
        PurchaseOrder po = PurchaseOrder.builder()
                .poNumber(poNumber)
                .vendorId(vendor.getId())
                .currency(currency)
                .totalAmount(total)
                .amountBilled(billed)
                .amountRemaining(remaining)
                .status(status)
                .issueDate(issueDate)
                .build();
        po = poRepo.save(po);

        Object liObj = s.get("lineItems");
        int savedLines = 0;
        if (liObj instanceof List<?> list) {
            int lineNo = 1;
            for (Object o : list) {
                if (!(o instanceof Map<?,?> m)) continue;
                BigDecimal qty = toBd(m.get("quantityOrdered"));
                BigDecimal price = toBd(m.get("unitPrice"));
                BigDecimal amt = toBd(m.get("lineAmount"));
                if (qty == null) qty = BigDecimal.ONE;
                if (price == null) price = amt != null ? amt : BigDecimal.ZERO;
                if (amt == null) amt = price.multiply(qty);
                PoLineItem li = PoLineItem.builder()
                        .poId(po.getId())
                        .lineNo(m.get("lineNo") instanceof Number n ? n.intValue() : lineNo++)
                        .description(str(m.get("description")))
                        .quantityOrdered(qty)
                        .quantityReceived(toBd(m.get("quantityReceived")) == null ? BigDecimal.ZERO : toBd(m.get("quantityReceived")))
                        .unitPrice(price)
                        .taxRate(toBd(m.get("taxRate")))
                        .lineAmount(amt)
                        .uom(strOr(m.get("uom"), "PCS"))
                        .build();
                lineRepo.save(li);
                savedLines++;
            }
        }

        resp.put("saved", true);
        resp.put("message", "PO saved successfully");
        resp.put("po", po);
        resp.put("lineItemsSaved", savedLines);
        resp.put("vendor", vendor.getLegalName());
        return resp;
    }

    private String extractJson(String s) {
        if (s == null) return "{}";
        int a = s.indexOf('{'); int b = s.lastIndexOf('}');
        if (a >= 0 && b > a) return s.substring(a, b + 1);
        return s.trim();
    }
    private String find(String text, String regex) {
        try { java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex, java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.MULTILINE).matcher(text == null ? "" : text);
            if (m.find()) return m.group(1).trim(); } catch (Exception ignored) {} return null;
    }
    private double parseNumber(String s) { if (s == null) return 0; try { return Double.parseDouble(s.replace(",", "").trim()); } catch (Exception e) { return 0; } }
    private String str(Object o) { return o == null ? null : String.valueOf(o).trim(); }
    private String strOr(Object o, String def) { String s = str(o); return (s == null || s.isBlank() || "null".equalsIgnoreCase(s)) ? def : s; }
    private boolean isBlank(String s) { return s == null || s.isBlank() || "null".equalsIgnoreCase(s); }
    private String normalize(String s) { return s == null ? "" : s.toLowerCase().replaceAll("[^a-z0-9 ]"," ").replaceAll("\\s+"," ").trim(); }
    private BigDecimal toBd(Object o) { if (o == null) return null; try { return new BigDecimal(String.valueOf(o).replace(",", "").trim()); } catch (Exception e) { return null; } }
    private LocalDate parseDate(String s) {
        if (s == null || s.isBlank() || "null".equalsIgnoreCase(s)) return null;
        try { return LocalDate.parse(s.trim()); } catch (Exception ignored) {}
        for (String fmt : List.of("d/M/yyyy","dd/MM/yyyy","d-M-yyyy","dd-MM-yyyy","yyyy/MM/dd")) {
            try { return LocalDate.parse(s.trim(), java.time.format.DateTimeFormatter.ofPattern(fmt)); } catch (Exception ignored) {}
        }
        return null;
    }
}
