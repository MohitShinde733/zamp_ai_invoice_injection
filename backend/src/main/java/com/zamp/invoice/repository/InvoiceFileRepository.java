package com.zamp.invoice.repository;
import com.zamp.invoice.entity.InvoiceFile;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
public interface InvoiceFileRepository extends JpaRepository<InvoiceFile, UUID> {}
