package com.zamp.invoice.invoice.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

@Entity @Table(name = "extracted_invoices")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ExtractedInvoice {
    @Id @GeneratedValue private UUID id;
    @Column(name="run_id", nullable=false) private UUID runId;
    @Column(name="invoice_file_id", nullable=false) private UUID invoiceFileId;
    @Column(name="matched_vendor_id") private UUID matchedVendorId;
    @Column(name="document_type", nullable=false) private String documentType;
    @Column(name="invoice_number_raw") private String invoiceNumberRaw;
    @Column(name="invoice_number_normalized") private String invoiceNumberNormalized;
    @Column(name="invoice_date") private LocalDate invoiceDate;
    @Column(name="po_number_raw") private String poNumberRaw;
    private String currency;
    @Column(name="subtotal_amount") private BigDecimal subtotalAmount;
    @Column(name="tax_amount") private BigDecimal taxAmount;
    @Column(name="total_amount") private BigDecimal totalAmount;
    private String gstin;
    @Column(name="billed_company_name") private String billedCompanyName;
    @Column(name="bank_account_last4") private String bankAccountLast4;
    @Column(name="extraction_confidence") private BigDecimal extractionConfidence;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="raw_extraction_json", columnDefinition = "jsonb") private Map<String,Object> rawExtractionJson;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name="normalized_json", columnDefinition = "jsonb") private Map<String,Object> normalizedJson;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @PrePersist void onCreate() { createdAt = OffsetDateTime.now(); }
}
