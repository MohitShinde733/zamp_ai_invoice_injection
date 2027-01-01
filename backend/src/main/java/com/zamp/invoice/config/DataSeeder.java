package com.zamp.invoice.config;

import com.zamp.invoice.entity.User;
import com.zamp.invoice.repository.UserRepository;
import com.zamp.invoice.model.Role;
import com.zamp.invoice.entity.PurchaseOrder;
import com.zamp.invoice.repository.PurchaseOrderRepository;
import com.zamp.invoice.entity.Vendor;
import com.zamp.invoice.entity.VendorBankAccount;
import com.zamp.invoice.repository.VendorBankAccountRepository;
import com.zamp.invoice.repository.VendorRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;

@Configuration
public class DataSeeder {

    @Bean
    CommandLineRunner seedData(UserRepository users, VendorRepository vendors, PurchaseOrderRepository pos, VendorBankAccountRepository bankRepo, PasswordEncoder encoder) {
        return args -> {
            if (users.findByEmail("admin@acme.com").isEmpty()) {
                users.save(User.builder().name("Admin").email("admin@acme.com").passwordHash(encoder.encode("Admin@123"))
                        .role(Role.ADMIN).active(true).build());
            }
            if (users.findByEmail("ap@acme.com").isEmpty()) {
                users.save(User.builder().name("AP Employee").email("ap@acme.com").passwordHash(encoder.encode("Ap@12345"))
                        .role(Role.AP_EMPLOYEE).active(true).build());
            }

            if (vendors.count() == 0) {
                Vendor v1 = vendors.save(Vendor.builder().legalName("Alpha Supplies Pvt Ltd").displayName("Alpha Supplies").gstin("29AAACA1111A1Z1").emailDomain("alphasupplies.com").contactPhone("080-40000001").status("APPROVED").build());
                Vendor v2 = vendors.save(Vendor.builder().legalName("Beta Office Solutions").displayName("Beta Office").gstin("29AAACB2222B1Z2").emailDomain("betaoffice.com").contactPhone("080-40000002").status("APPROVED").build());
                Vendor v3 = vendors.save(Vendor.builder().legalName("Gamma IT Services").displayName("Gamma IT").gstin("29AAACG3333C1Z3").emailDomain("gammait.com").contactPhone("080-40000003").status("APPROVED").build());
                Vendor v4 = vendors.save(Vendor.builder().legalName("Delta Logistics").displayName("Delta Logistics").gstin("29AAACD4444D1Z4").emailDomain("deltalogistics.com").contactPhone("080-40000004").status("APPROVED").build());
                Vendor v5 = vendors.save(Vendor.builder().legalName("Epsilon Stationery Mart").displayName("Epsilon Mart").gstin("29AAACE5555E1Z5").emailDomain("epsilonmart.com").contactPhone("080-40000005").status("APPROVED").build());
                Vendor v6 = vendors.save(Vendor.builder().legalName("Zeta Industrial Parts").displayName("Zeta Industrial").gstin("29AAACZ6666F1Z6").emailDomain("zetaindustrial.com").contactPhone("080-40000006").status("APPROVED").build());
                Vendor v7 = vendors.save(Vendor.builder().legalName("Eta Facility Services").displayName("Eta Facility").gstin("29AAACE7777G1Z7").emailDomain("etafacility.com").contactPhone("080-40000007").status("APPROVED").build());
                Vendor v8 = vendors.save(Vendor.builder().legalName("Theta Maintenance Co").displayName("Theta Maintenance").gstin("29AAACT8888H1Z8").emailDomain("thetamaint.com").contactPhone("080-40000008").status("APPROVED").build());

                // Happy flow POs
                pos.save(po("PO-1001", v1, "383500.00", "2026-03-01"));
                pos.save(po("PO-1002", v2, "94400.00", "2026-03-01"));
                pos.save(po("PO-1003", v3, "177000.00", "2026-03-01"));
                pos.save(po("PO-1004", v4, "29500.00", "2026-03-01"));
                pos.save(po("PO-1005", v5, "67200.00", "2026-03-01"));
                // One PO two invoices
                pos.save(po("PO-2001", v6, "118000.00", "2026-03-10"));
                // Two POs one invoice
                pos.save(po("PO-3001", v7, "59000.00", "2026-03-01"));
                pos.save(po("PO-3002", v7, "35400.00", "2026-03-01"));
                // Rotated
                pos.save(po("PO-4001", v8, "16520.00", "2026-03-15"));
                // Messy
                pos.save(po("PO-5001", v1, "28320.00", "2026-03-20"));

                // Bank master data (used for bank fraud/validation checks)
                bankRepo.save(bank(v1, "123456789001", "9001", "HDFC0001001"));
                bankRepo.save(bank(v2, "123456789002", "9002", "ICIC0002002"));
                bankRepo.save(bank(v3, "123456789003", "9003", "SBIN0003003"));
                bankRepo.save(bank(v4, "123456789004", "9004", "HDFC0004004"));
                bankRepo.save(bank(v4, "123456789004", "9004", "AXIS0004004")); // alternate seen in mock
                bankRepo.save(bank(v5, "123456789005", "9005", "AXIS0005005"));
                bankRepo.save(bank(v5, "123456789005", "9005", "KKBK0005005")); // alternate seen in mock
                bankRepo.save(bank(v6, "123456789006", "9006", "HDFC0006006"));
                bankRepo.save(bank(v7, "123456789007", "9007", "ICIC0007007"));
                bankRepo.save(bank(v8, "123456789008", "9008", "HDFC0008008"));
                bankRepo.save(bank(v8, "123456789008", "9008", "SBIN0008008")); // alternate seen in mock
            }

            if (users.findByEmail("vendor@alphasupplies.com").isEmpty()) {
                Vendor alpha = vendors.findByGstin("29AAACA1111A1Z1").orElse(null);
                if (alpha != null) {
                    users.save(User.builder()
                            .name("Alpha Supplies Vendor")
                            .email("vendor@alphasupplies.com")
                            .passwordHash(encoder.encode("Vendor@123"))
                            .role(Role.VENDOR)
                            .vendorId(alpha.getId())
                            .active(true)
                            .build());
                }
            }
        };
    }

    private PurchaseOrder po(String no, Vendor v, String total, String date) {
        BigDecimal t = new BigDecimal(total);
        return PurchaseOrder.builder().poNumber(no).vendorId(v.getId()).currency("INR")
                .totalAmount(t).amountBilled(BigDecimal.ZERO).amountRemaining(t)
                .status("OPEN").issueDate(LocalDate.parse(date)).build();
    }

    private VendorBankAccount bank(Vendor v, String accountNumber, String last4, String ifsc) {
        return VendorBankAccount.builder()
                .vendorId(v.getId())
                .accountNumberEncrypted("seeded-" + accountNumber) // placeholder; real app should encrypt
                .accountNumberLast4(last4)
                .ifsc(ifsc)
                .primary(true)
                .active(true)
                .build();
    }
}
