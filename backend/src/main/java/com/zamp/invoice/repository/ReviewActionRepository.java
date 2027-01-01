package com.zamp.invoice.repository;
import com.zamp.invoice.entity.ReviewAction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface ReviewActionRepository extends JpaRepository<ReviewAction, UUID> {
    List<ReviewAction> findByRunIdOrderByCreatedAtDesc(UUID runId);
}
