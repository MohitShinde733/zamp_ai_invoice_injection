package com.zamp.invoice.invoice;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

@Service
public class StorageService {
    private final S3Client s3Client;
    private final String bucket;
    private final String mode;
    private final Path localRoot;

    public StorageService(ObjectProvider<S3Client> s3ClientProvider,
                          @Value("${app.storage.bucket}") String bucket,
                          @Value("${app.storage.mode:s3}") String mode,
                          @Value("${app.storage.local-dir:./data/storage}") String localDir) {
        this.s3Client = s3ClientProvider.getIfAvailable();
        this.bucket = bucket;
        this.mode = mode;
        this.localRoot = Path.of(localDir);
    }

    @PostConstruct
    public void ensureBucket() {
        if (isLocal()) {
            try {
                Files.createDirectories(localRoot.resolve(bucket));
            } catch (IOException ignored) {}
            return;
        }
        requireS3();
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
        } catch (Exception e) {
            try {
                s3Client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
            } catch (Exception ignored) {
                // bucket may already exist or be created by another process
            }
        }
    }

    public String uploadPdf(MultipartFile file) throws IOException {
        String key = "invoices/" + UUID.randomUUID() + "-" + sanitize(file.getOriginalFilename());
        if (isLocal()) {
            Path target = localRoot.resolve(bucket).resolve(key);
            Files.createDirectories(target.getParent());
            Files.write(target, file.getBytes());
            return key;
        }
        requireS3();
        s3Client.putObject(PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(key)
                        .contentType(file.getContentType() == null ? "application/pdf" : file.getContentType())
                        .build(),
                RequestBody.fromBytes(file.getBytes()));
        return key;
    }

    public byte[] download(String key) {
        if (isLocal()) {
            try {
                return Files.readAllBytes(localRoot.resolve(bucket).resolve(key));
            } catch (IOException e) {
                throw new RuntimeException("Failed to read local file: " + key, e);
            }
        }
        requireS3();
        return s3Client.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(key).build()).asByteArray();
    }

    public String bucket() { return bucket; }

    private boolean isLocal() {
        return "local".equalsIgnoreCase(mode);
    }

    private void requireS3() {
        if (s3Client == null) {
            throw new IllegalStateException("S3 storage mode is enabled but S3 client is not configured (missing app.storage.* S3 settings)");
        }
    }

    private String sanitize(String name) {
        if (name == null || name.isBlank()) return "invoice.pdf";
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }
}
