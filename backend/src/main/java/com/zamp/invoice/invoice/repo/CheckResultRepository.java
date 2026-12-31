package com.zamp.invoice.invoice.repo;
import com.zamp.invoice.invoice.model.CheckResult;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface CheckResultRepository extends JpaRepository<CheckResult, UUID> {
    List<CheckResult> findByRunId(UUID runId);
}
