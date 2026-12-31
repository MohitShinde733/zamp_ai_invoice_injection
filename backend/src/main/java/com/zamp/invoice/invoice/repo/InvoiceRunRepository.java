package com.zamp.invoice.invoice.repo;
import com.zamp.invoice.invoice.model.InvoiceRun;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface InvoiceRunRepository extends JpaRepository<InvoiceRun, UUID> {
    List<InvoiceRun> findAllByOrderByCreatedAtDesc();
}
