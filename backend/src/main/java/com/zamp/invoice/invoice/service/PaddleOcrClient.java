package com.zamp.invoice.invoice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@Component
public class PaddleOcrClient {
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String baseUrl;
    private final String engine;

    public PaddleOcrClient(ObjectMapper objectMapper,
                           @Value("${app.ocr.service-url:http://localhost:8001}") String baseUrl,
                           @Value("${app.ocr.engine:paddle}") String engine) {
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl;
        this.engine = engine;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public boolean isEnabled() {
        return "paddle".equalsIgnoreCase(engine);
    }

    public OcrResponse ocrPng(byte[] pngBytes) throws Exception {
        String boundary = "----zamp" + UUID.randomUUID();
        byte[] body = multipart(boundary, "file", "page.png", "image/png", pngBytes);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl.replaceAll("/$", "") + "/ocr"))
                .timeout(Duration.ofSeconds(45))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("PaddleOCR HTTP " + response.statusCode() + ": " + response.body());
        }
        Map<?, ?> map = objectMapper.readValue(response.body(), Map.class);
        String text = map.get("text") == null ? "" : String.valueOf(map.get("text"));
        double confidence = 0.0;
        Object conf = map.get("confidence");
        if (conf instanceof Number n) confidence = n.doubleValue();
        else if (conf != null) {
            try { confidence = Double.parseDouble(String.valueOf(conf)); } catch (Exception ignored) {}
        }
        return new OcrResponse(text, confidence);
    }

    private byte[] multipart(String boundary, String field, String filename, String contentType, byte[] bytes) throws Exception {
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n";
        String tail = "\r\n--" + boundary + "--\r\n";
        byte[] h = head.getBytes();
        byte[] t = tail.getBytes();
        byte[] out = new byte[h.length + bytes.length + t.length];
        System.arraycopy(h, 0, out, 0, h.length);
        System.arraycopy(bytes, 0, out, h.length, bytes.length);
        System.arraycopy(t, 0, out, h.length + bytes.length, t.length);
        return out;
    }

    public record OcrResponse(String text, double confidence) {}
}
