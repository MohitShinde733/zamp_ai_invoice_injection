package com.zamp.invoice.po;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface PoLineItemRepository extends JpaRepository<PoLineItem, UUID> {
    List<PoLineItem> findByPoIdOrderByLineNoAsc(UUID poId);
}
