package com.zamp.invoice.invoice.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Entity @Table(name = "run_stage_logs")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RunStageLog {
    @Id @GeneratedValue private UUID id;
    @Column(name="run_id", nullable=false) private UUID runId;
    @Column(name="stage_order", nullable=false) private Integer stageOrder;
    @Column(name="stage_name", nullable=false) private String stageName;
    @Column(name="status", nullable=false) private String status;
    private String message;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="details_json", columnDefinition = "jsonb") private Map<String,Object> detailsJson;
    @Column(name="started_at", nullable=false) private OffsetDateTime startedAt;
    @Column(name="ended_at") private OffsetDateTime endedAt;
    @PrePersist void onCreate() { if (startedAt == null) startedAt = OffsetDateTime.now(); }
}
