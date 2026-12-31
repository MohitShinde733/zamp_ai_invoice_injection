package com.zamp.invoice.invoice.repo;
import com.zamp.invoice.invoice.model.ReviewAction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface ReviewActionRepository extends JpaRepository<ReviewAction, UUID> {
    List<ReviewAction> findByRunIdOrderByCreatedAtDesc(UUID runId);
}
