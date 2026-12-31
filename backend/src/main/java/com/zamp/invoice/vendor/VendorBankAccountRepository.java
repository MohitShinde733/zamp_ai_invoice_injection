package com.zamp.invoice.vendor;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface VendorBankAccountRepository extends JpaRepository<VendorBankAccount, UUID> {
    List<VendorBankAccount> findByVendorIdAndActiveTrue(UUID vendorId);
}
