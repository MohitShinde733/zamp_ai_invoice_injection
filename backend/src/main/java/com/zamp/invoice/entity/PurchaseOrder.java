package com.zamp.invoice.entity;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity @Table(name="purchase_orders")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PurchaseOrder {
    @Id @GeneratedValue private UUID id;
    @Column(name="po_number", nullable=false, unique=true) private String poNumber;
    @Column(name="vendor_id", nullable=false) private UUID vendorId;
    @Column(nullable=false) private String currency;
    @Column(name="total_amount", nullable=false) private BigDecimal totalAmount;
    @Column(name="amount_billed", nullable=false) private BigDecimal amountBilled;
    @Column(name="amount_remaining", nullable=false) private BigDecimal amountRemaining;
    @Column(nullable=false) private String status;
    @Column(name="issue_date") private LocalDate issueDate;
    @Column(name="created_by") private UUID createdBy;
    @Column(name="created_at", nullable=false) private OffsetDateTime createdAt;
    @Column(name="updated_at", nullable=false) private OffsetDateTime updatedAt;
    @PrePersist void onCreate(){ createdAt=OffsetDateTime.now(); updatedAt=createdAt; if(amountBilled==null) amountBilled=BigDecimal.ZERO; if(amountRemaining==null) amountRemaining=totalAmount; if(currency==null) currency="INR"; }
    @PreUpdate void onUpdate(){ updatedAt=OffsetDateTime.now(); }
}
