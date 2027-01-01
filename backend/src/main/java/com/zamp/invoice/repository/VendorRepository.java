package com.zamp.invoice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;
import com.zamp.invoice.entity.Vendor;

public interface VendorRepository extends JpaRepository<Vendor, UUID> {
    Optional<Vendor> findByGstin(String gstin);
}
