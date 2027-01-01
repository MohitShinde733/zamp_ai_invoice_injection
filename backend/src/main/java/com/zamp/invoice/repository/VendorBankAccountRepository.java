package com.zamp.invoice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
import com.zamp.invoice.entity.VendorBankAccount;

public interface VendorBankAccountRepository extends JpaRepository<VendorBankAccount, UUID> {
    List<VendorBankAccount> findByVendorIdAndActiveTrue(UUID vendorId);
}
