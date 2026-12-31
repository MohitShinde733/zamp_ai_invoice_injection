package com.zamp.invoice.invoice.repo;
import com.zamp.invoice.invoice.model.InvoiceFile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface InvoiceFileRepository extends JpaRepository<InvoiceFile, UUID> {}
