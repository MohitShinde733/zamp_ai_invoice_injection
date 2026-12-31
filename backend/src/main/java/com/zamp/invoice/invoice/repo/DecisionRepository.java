package com.zamp.invoice.invoice.repo;
import com.zamp.invoice.invoice.model.Decision;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface DecisionRepository extends JpaRepository<Decision, UUID> {
    Optional<Decision> findByRunId(UUID runId);
}
