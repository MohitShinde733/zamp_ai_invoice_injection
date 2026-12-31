package com.zamp.invoice.invoice.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Entity @Table(name = "check_results")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CheckResult {
    @Id @GeneratedValue private UUID id;
    @Column(name="run_id", nullable=false) private UUID runId;
    @Column(name="extracted_invoice_id") private UUID extractedInvoiceId;
    @Column(nullable=false) private String category;
    @Column(name="check_code", nullable=false) private String checkCode;
    @Column(nullable=false) private String result; // PASS FAIL WARN
    @Column(name="failure_outcome") private String failureOutcome; // HOLD REVIEW REJECT
    private BigDecimal confidence;
    @Column(nullable=false) private String message;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="evidence_json", columnDefinition = "jsonb") private Map<String,Object> evidenceJson;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @PrePersist void onCreate() { createdAt = OffsetDateTime.now(); }
}
