package com.zamp.invoice.repository;
import com.zamp.invoice.entity.Decision;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
public interface DecisionRepository extends JpaRepository<Decision, UUID> {
    Optional<Decision> findByRunId(UUID runId);
}
