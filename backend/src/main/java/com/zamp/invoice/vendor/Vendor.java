package com.zamp.invoice.vendor;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "vendors")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Vendor {
    @Id @GeneratedValue
    private UUID id;
    @Column(name = "legal_name", nullable = false)
    private String legalName;
    @Column(name = "display_name")
    private String displayName;
    private String gstin;
    private String pan;
    @Column(name = "email_domain")
    private String emailDomain;
    @Column(name = "contact_phone")
    private String contactPhone;
    @Column(nullable = false)
    private String status; // PENDING_APPROVAL, APPROVED, BLOCKED
    @Column(name = "approved_at")
    private OffsetDateTime approvedAt;
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist void onCreate() { createdAt = OffsetDateTime.now(); updatedAt = createdAt; }
    @PreUpdate void onUpdate() { updatedAt = OffsetDateTime.now(); }
}
