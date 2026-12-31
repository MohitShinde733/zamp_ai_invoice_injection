package com.zamp.invoice.invoice.repo;
import com.zamp.invoice.invoice.model.ExtractedInvoice;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface ExtractedInvoiceRepository extends JpaRepository<ExtractedInvoice, UUID> {
    List<ExtractedInvoice> findByRunId(UUID runId);
    Optional<ExtractedInvoice> findFirstByInvoiceNumberNormalizedAndMatchedVendorId(String normalized, UUID vendorId);
    List<ExtractedInvoice> findByInvoiceNumberNormalized(String normalized);
}
