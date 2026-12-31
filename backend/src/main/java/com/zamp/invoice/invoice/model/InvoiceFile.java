package com.zamp.invoice.invoice.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name = "invoice_files")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class InvoiceFile {
    @Id @GeneratedValue private UUID id;
    @Column(name="uploaded_by_user_id", nullable=false) private UUID uploadedByUserId;
    @Column(name="vendor_id") private UUID vendorId;
    @Column(name="source_channel", nullable=false) private String sourceChannel;
    @Column(name="original_file_name", nullable=false) private String originalFileName;
    @Column(name="storage_bucket", nullable=false) private String storageBucket;
    @Column(name="storage_key", nullable=false) private String storageKey;
    @Column(name="file_sha256", nullable=false, columnDefinition = "bpchar(64)") private String fileSha256;
    @Column(name="file_size_bytes", nullable=false) private Long fileSizeBytes;
    @Column(name="page_count") private Integer pageCount;
    @Column(name="upload_status", nullable=false) private String uploadStatus;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @PrePersist void onCreate() { createdAt = OffsetDateTime.now(); }
}
