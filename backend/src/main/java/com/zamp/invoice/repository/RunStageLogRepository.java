package com.zamp.invoice.repository;
import com.zamp.invoice.entity.RunStageLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface RunStageLogRepository extends JpaRepository<RunStageLog, UUID> {
    List<RunStageLog> findByRunIdOrderByStageOrderAscStartedAtAsc(UUID runId);
}
