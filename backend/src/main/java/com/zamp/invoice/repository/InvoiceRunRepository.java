package com.zamp.invoice.repository;
import com.zamp.invoice.entity.InvoiceRun;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface InvoiceRunRepository extends JpaRepository<InvoiceRun, UUID> {
    List<InvoiceRun> findAllByOrderByCreatedAtDesc();
}
