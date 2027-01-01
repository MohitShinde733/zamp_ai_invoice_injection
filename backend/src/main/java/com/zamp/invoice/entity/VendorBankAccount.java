package com.zamp.invoice.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "vendor_bank_accounts")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class VendorBankAccount {
    @Id @GeneratedValue
    private UUID id;
    @Column(name = "vendor_id", nullable = false)
    private UUID vendorId;
    @Column(name = "account_number_encrypted", nullable = false)
    private String accountNumberEncrypted;
    @Column(name = "account_number_last4")
    private String accountNumberLast4;
    private String ifsc;
    @Column(name = "is_primary", nullable = false)
    private boolean primary;
    @Column(name = "is_active", nullable = false)
    private boolean active;
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;
    @PrePersist void onCreate() { createdAt = OffsetDateTime.now(); }
}
