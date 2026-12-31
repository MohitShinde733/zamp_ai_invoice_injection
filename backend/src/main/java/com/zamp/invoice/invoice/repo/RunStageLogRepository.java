package com.zamp.invoice.invoice.repo;
import com.zamp.invoice.invoice.model.RunStageLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface RunStageLogRepository extends JpaRepository<RunStageLog, UUID> {
    List<RunStageLog> findByRunIdOrderByStageOrderAscStartedAtAsc(UUID runId);
}
