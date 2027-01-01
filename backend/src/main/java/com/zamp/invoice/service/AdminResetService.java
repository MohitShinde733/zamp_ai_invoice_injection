package com.zamp.invoice.service;

import com.zamp.invoice.entity.User;
import com.zamp.invoice.repository.UserRepository;
import com.zamp.invoice.model.Role;
import com.zamp.invoice.entity.PoLineItem;
import com.zamp.invoice.repository.PoLineItemRepository;
import com.zamp.invoice.entity.PurchaseOrder;
import com.zamp.invoice.repository.PurchaseOrderRepository;
import com.zamp.invoice.entity.Vendor;
import com.zamp.invoice.repository.VendorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import com.zamp.invoice.config.DataSeeder;

@Service
public class AdminResetService {
    private static final Logger log = LoggerFactory.getLogger(AdminResetService.class);

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final VendorRepository vendors;
    private final PurchaseOrderRepository poRepo;
    private final PoLineItemRepository lineRepo;
    private final PasswordEncoder encoder;

    public AdminResetService(JdbcTemplate jdbc, UserRepository users, VendorRepository vendors,
                             PurchaseOrderRepository poRepo, PoLineItemRepository lineRepo,
                             PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.users = users;
        this.vendors = vendors;
        this.poRepo = poRepo;
        this.lineRepo = lineRepo;
        this.encoder = encoder;
    }

    @Transactional
    public Map<String, Object> resetAndReseedPurchaseOrders() {
        log.warn("Admin requested database reset + PO reseed");

        // Truncate all application tables (keeps Flyway schema history intact).
        jdbc.execute("TRUNCATE TABLE " +
                "review_actions, decisions, check_results, run_stage_logs, " +
                "extracted_invoice_lines, extracted_invoices, invoice_runs, invoice_files, " +
                "po_line_items, purchase_orders, " +
                "vendor_change_requests, vendor_bank_accounts, credit_notes, " +
                "policy_chunks, policy_documents, " +
                "users, vendors " +
                "RESTART IDENTITY CASCADE");

        // Reseed minimal users so the app remains usable (same credentials as DataSeeder).
        users.save(User.builder().name("Admin").email("admin@acme.com")
                .passwordHash(encoder.encode("Admin@123")).role(Role.ADMIN).active(true).build());
        users.save(User.builder().name("AP Employee").email("ap@acme.com")
                .passwordHash(encoder.encode("Ap@12345")).role(Role.AP_EMPLOYEE).active(true).build());

        // Vendors are required by purchase_orders FK.
        List<Vendor> vendorList = seedVendors();

        // A vendor login (optional but handy for demo).
        Vendor alpha = vendorList.get(0);
        users.save(User.builder().name("Alpha Supplies Vendor").email("vendor@alphasupplies.com")
                .passwordHash(encoder.encode("Vendor@123")).role(Role.VENDOR)
                .vendorId(alpha.getId()).active(true).build());

        SeedResult result = seedPurchaseOrders(vendorList);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("message", "Database truncated and repopulated with purchase orders only.");
        resp.put("tablesTruncated", List.of(
                "review_actions","decisions","check_results","run_stage_logs",
                "extracted_invoice_lines","extracted_invoices","invoice_runs","invoice_files",
                "po_line_items","purchase_orders","vendor_change_requests","vendor_bank_accounts",
                "credit_notes","policy_chunks","policy_documents","users","vendors"));
        resp.put("usersReseeded", 3);
        resp.put("vendorsReseeded", vendorList.size());
        resp.put("purchaseOrdersCreated", result.poCount);
        resp.put("poLineItemsCreated", result.lineCount);
        resp.put("note", "Only users/vendors (required for login & PO FK) and purchase orders were repopulated. All other data was cleared.");
        return resp;
    }

    private List<Vendor> seedVendors() {
        List<Vendor> list = new ArrayList<>();
        list.add(vendors.save(Vendor.builder().legalName("Alpha Supplies Pvt Ltd").displayName("Alpha Supplies").gstin("29AAACA1111A1Z1").emailDomain("alphasupplies.com").contactPhone("080-40000001").status("APPROVED").build()));
        list.add(vendors.save(Vendor.builder().legalName("Beta Office Solutions").displayName("Beta Office").gstin("29AAACB2222B1Z2").emailDomain("betaoffice.com").contactPhone("080-40000002").status("APPROVED").build()));
        list.add(vendors.save(Vendor.builder().legalName("Gamma IT Services").displayName("Gamma IT").gstin("29AAACG3333C1Z3").emailDomain("gammait.com").contactPhone("080-40000003").status("APPROVED").build()));
        list.add(vendors.save(Vendor.builder().legalName("Delta Logistics").displayName("Delta Logistics").gstin("29AAACD4444D1Z4").emailDomain("deltalogistics.com").contactPhone("080-40000004").status("APPROVED").build()));
        list.add(vendors.save(Vendor.builder().legalName("Epsilon Stationery Mart").displayName("Epsilon Mart").gstin("29AAACE5555E1Z5").emailDomain("epsilonmart.com").contactPhone("080-40000005").status("APPROVED").build()));
        list.add(vendors.save(Vendor.builder().legalName("Zeta Industrial Parts").displayName("Zeta Industrial").gstin("29AAACZ6666F1Z6").emailDomain("zetaindustrial.com").contactPhone("080-40000006").status("APPROVED").build()));
        list.add(vendors.save(Vendor.builder().legalName("Eta Facility Services").displayName("Eta Facility").gstin("29AAACE7777G1Z7").emailDomain("etafacility.com").contactPhone("080-40000007").status("APPROVED").build()));
        list.add(vendors.save(Vendor.builder().legalName("Theta Maintenance Co").displayName("Theta Maintenance").gstin("29AAACT8888H1Z8").emailDomain("thetamaint.com").contactPhone("080-40000008").status("APPROVED").build()));
        return list;
    }

    private SeedResult seedPurchaseOrders(List<Vendor> vendorList) {
        String[] itemNames = {
                "Laptop", "Monitor", "Keyboard", "Mouse", "Office Chair", "Desk",
                "Printer Paper A4", "Toner Cartridge", "Network Switch", "Ethernet Cable",
                "Server Maintenance", "Cloud Hosting", "Software License", "USB Hub",
                "Webcam", "Headset", "Projector", "Whiteboard", "Marker Set",
                "Cleaning Service", "Security Service", "Courier Service", "Packaging Material",
                "Steel Bolts", "Ball Bearings", "Hydraulic Oil", "Safety Gloves",
                "Air Filter", "Copper Wire", "LED Panel", "Extension Cord", "Power Adapter"
        };
        String[] uoms = {"PCS", "BOX", "SET", "KG", "LTR", "HRS", "MONTH", "PACK"};
        BigDecimal[] taxRates = {
                new BigDecimal("0.00"), new BigDecimal("5.00"), new BigDecimal("12.00"), new BigDecimal("18.00")
        };
        String[] statuses = {"OPEN", "OPEN", "OPEN", "OPEN", "CLOSED", "CANCELLED"}; // weighted toward OPEN

        Random rnd = new Random(20260401L); // deterministic for reproducibility
        int poCount = 0;
        int lineCount = 0;

        for (int i = 1; i <= 100; i++) {
            Vendor vendor = vendorList.get((i - 1) % vendorList.size());
            String poNumber = String.format("PO-%04d", 1000 + i);
            LocalDate issueDate = LocalDate.of(2026, 1, 1).plusDays(rnd.nextInt(120));
            String status = statuses[rnd.nextInt(statuses.length)];

            int lineItemCount = 2 + rnd.nextInt(4); // 2-5
            List<PoLineItem> lines = new ArrayList<>();
            BigDecimal total = BigDecimal.ZERO;

            for (int li = 1; li <= lineItemCount; li++) {
                String desc = itemNames[rnd.nextInt(itemNames.length)];
                String uom = uoms[rnd.nextInt(uoms.length)];
                BigDecimal qty = BigDecimal.valueOf(1 + rnd.nextInt(20));
                // unit price between 100 and 50000 with 2 decimals
                BigDecimal unitPrice = BigDecimal.valueOf(100 + rnd.nextInt(49901))
                        .setScale(2, RoundingMode.HALF_UP);
                BigDecimal taxRate = taxRates[rnd.nextInt(taxRates.length)];
                BigDecimal base = unitPrice.multiply(qty).setScale(2, RoundingMode.HALF_UP);
                BigDecimal taxAmt = base.multiply(taxRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
                BigDecimal lineAmount = base.add(taxAmt).setScale(2, RoundingMode.HALF_UP);
                total = total.add(lineAmount);

                lines.add(PoLineItem.builder()
                        .lineNo(li)
                        .description(desc)
                        .quantityOrdered(qty.setScale(3, RoundingMode.HALF_UP))
                        .quantityReceived(BigDecimal.ZERO.setScale(3, RoundingMode.HALF_UP))
                        .unitPrice(unitPrice)
                        .taxRate(taxRate)
                        .lineAmount(lineAmount)
                        .uom(uom)
                        .build());
            }

            total = total.setScale(2, RoundingMode.HALF_UP);
            BigDecimal billed = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            // For some CLOSED POs, mark fully billed for realism.
            if ("CLOSED".equals(status)) {
                billed = total;
            } else if (rnd.nextInt(5) == 0) {
                // occasionally partially billed
                billed = total.multiply(new BigDecimal("0.25")).setScale(2, RoundingMode.HALF_UP);
            }
            BigDecimal remaining = total.subtract(billed).setScale(2, RoundingMode.HALF_UP);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) remaining = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

            PurchaseOrder po = PurchaseOrder.builder()
                    .poNumber(poNumber)
                    .vendorId(vendor.getId())
                    .currency("INR")
                    .totalAmount(total)
                    .amountBilled(billed)
                    .amountRemaining(remaining)
                    .status(status)
                    .issueDate(issueDate)
                    .build();
            po = poRepo.save(po);

            for (PoLineItem li : lines) {
                li.setPoId(po.getId());
                lineRepo.save(li);
                lineCount++;
            }
            poCount++;
        }

        return new SeedResult(poCount, lineCount);
    }

    private static class SeedResult {
        final int poCount;
        final int lineCount;
        SeedResult(int poCount, int lineCount) { this.poCount = poCount; this.lineCount = lineCount; }
    }
}
