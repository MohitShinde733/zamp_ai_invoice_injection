package com.zamp.invoice.entity;
import jakarta.persistence.*;
import lombok.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity @Table(name="po_line_items")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class PoLineItem {
    @Id @GeneratedValue private UUID id;
    @Column(name="po_id", nullable=false) private UUID poId;
    @Column(name="line_no", nullable=false) private Integer lineNo;
    private String description;
    @Column(name="quantity_ordered", nullable=false) private BigDecimal quantityOrdered;
    @Column(name="quantity_received", nullable=false) private BigDecimal quantityReceived;
    @Column(name="unit_price", nullable=false) private BigDecimal unitPrice;
    @Column(name="tax_rate") private BigDecimal taxRate;
    @Column(name="line_amount", nullable=false) private BigDecimal lineAmount;
    private String uom;
}
