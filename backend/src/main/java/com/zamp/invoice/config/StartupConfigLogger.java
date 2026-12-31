package com.zamp.invoice.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class StartupConfigLogger {
    private static final Logger log = LoggerFactory.getLogger(StartupConfigLogger.class);

    @Value("${spring.datasource.url:}")
    private String dbUrl;

    @Value("${spring.datasource.username:}")
    private String dbUsername;

    @Value("${spring.datasource.password:}")
    private String dbPassword;

    @Value("${spring.ai.openai.api-key:}")
    private String openRouterApiKey;

    @Value("${spring.ai.openai.base-url:}")
    private String openRouterBaseUrl;

    @Value("${spring.ai.openai.chat.options.model:}")
    private String chatModel;

    @Value("${spring.ai.openai.embedding.options.model:}")
    private String embeddingModel;

    @Value("${app.jwt.secret:}")
    private String jwtSecret;

    @Value("${app.ocr.engine:}")
    private String ocrEngine;

    @Value("${app.ocr.service-url:}")
    private String ocrServiceUrl;

    @Value("${app.storage.mode:}")
    private String storageMode;

    @Value("${app.storage.local-dir:}")
    private String storageLocalDir;

    @Value("${app.storage.endpoint:}")
    private String s3Endpoint;

    @Value("${app.storage.bucket:}")
    private String s3Bucket;

    @Value("${app.storage.access-key:}")
    private String s3AccessKey;

    @Value("${app.storage.secret-key:}")
    private String s3SecretKey;

    @Value("${server.port:}")
    private String serverPort;

    @EventListener(ApplicationReadyEvent.class)
    public void logConfig() {
        log.info("=== Application configuration check ===");
        logConfigValue("server.port", serverPort, false);
        logConfigValue("spring.datasource.url", dbUrl, false);
        logConfigValue("spring.datasource.username", dbUsername, false);
        logConfigValue("spring.datasource.password", dbPassword, true);
        logConfigValue("openrouter.api-key", openRouterApiKey, true);
        logConfigValue("openrouter.base-url", openRouterBaseUrl, false);
        logConfigValue("openrouter.chat-model", chatModel, false);
        logConfigValue("openrouter.embedding-model", embeddingModel, false);
        logConfigValue("app.jwt.secret", jwtSecret, true);
        logConfigValue("app.ocr.engine", ocrEngine, false);
        logConfigValue("app.ocr.service-url", ocrServiceUrl, false);
        logConfigValue("app.storage.mode", storageMode, false);
        logConfigValue("app.storage.local-dir", storageLocalDir, false);
        logConfigValue("app.storage.s3.endpoint", s3Endpoint, false);
        logConfigValue("app.storage.s3.bucket", s3Bucket, false);
        logConfigValue("app.storage.s3.access-key", s3AccessKey, true);
        logConfigValue("app.storage.s3.secret-key", s3SecretKey, true);
        log.info("=== End configuration check ===");
    }

    private void logConfigValue(String name, String value, boolean secret) {
        if (value == null || value.isBlank()) {
            log.warn("Config {} = (NOT SET)", name);
            return;
        }
        String display = secret ? mask(value) : value;
        log.info("Config {} = {}", name, display);
    }

    private String mask(String value) {
        if (value == null || value.isBlank()) return "(NOT SET)";
        String trimmed = value.trim();
        if (trimmed.length() <= 6) {
            return "****";
        }
        int keep = Math.min(4, trimmed.length() / 4);
        String start = trimmed.substring(0, keep);
        String end = trimmed.substring(trimmed.length() - keep);
        return start + "****" + end + " (len=" + trimmed.length() + ")";
    }
}
