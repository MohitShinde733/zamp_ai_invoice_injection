package com.zamp.invoice.invoice.model;

import jakarta.persistence.*;
import lombok.*;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name = "review_actions")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ReviewAction {
    @Id @GeneratedValue private UUID id;
    @Column(name="run_id", nullable=false) private UUID runId;
    @Column(name="extracted_invoice_id") private UUID extractedInvoiceId;
    @Column(name="action_by_user_id", nullable=false) private UUID actionByUserId;
    @Column(nullable=false) private String action;
    private String comment;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @PrePersist void onCreate() { createdAt = OffsetDateTime.now(); }
}
