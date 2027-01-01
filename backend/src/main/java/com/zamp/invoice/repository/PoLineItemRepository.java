package com.zamp.invoice.repository;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
import com.zamp.invoice.entity.PoLineItem;
public interface PoLineItemRepository extends JpaRepository<PoLineItem, UUID> {
    List<PoLineItem> findByPoIdOrderByLineNoAsc(UUID poId);
}
