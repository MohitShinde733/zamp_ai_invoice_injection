package com.zamp.invoice.invoice.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Entity @Table(name = "decisions")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class Decision {
    @Id @GeneratedValue private UUID id;
    @Column(name="run_id", nullable=false) private UUID runId;
    @Column(name="extracted_invoice_id") private UUID extractedInvoiceId;
    @Column(nullable=false) private String outcome;
    @Column(name="decisive_reason", nullable=false) private String decisiveReason;
    @Column(name="explanation_summary", nullable=false) private String explanationSummary;
    @Column(name="next_action") private String nextAction;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="all_failures_json", columnDefinition = "jsonb") private Map<String,Object> allFailuresJson;
    @Column(name="decided_at", nullable=false) private OffsetDateTime decidedAt;
    @PrePersist void onCreate() { decidedAt = OffsetDateTime.now(); }
}
