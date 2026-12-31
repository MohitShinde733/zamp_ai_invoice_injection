package com.zamp.invoice.invoice.model;

import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name = "invoice_runs")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class InvoiceRun {
    @Id @GeneratedValue private UUID id;
    @Column(name="invoice_file_id", nullable=false) private UUID invoiceFileId;
    @Column(name="parent_run_id") private UUID parentRunId;
    @Column(name="triggered_by_user_id") private UUID triggeredByUserId;
    @Column(name="run_status", nullable=false) private String runStatus;
    @Column(name="final_outcome") private String finalOutcome;
    @Column(name="overall_confidence") private BigDecimal overallConfidence;
    @Column(name="started_at") private OffsetDateTime startedAt;
    @Column(name="completed_at") private OffsetDateTime completedAt;
    @Column(name="error_message") private String errorMessage;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @PrePersist void onCreate() { createdAt = OffsetDateTime.now(); }
}
