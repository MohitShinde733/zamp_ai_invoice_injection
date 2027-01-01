package com.zamp.invoice.controller;

import com.zamp.invoice.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.zamp.invoice.entity.User;
import com.zamp.invoice.entity.Vendor;
import com.zamp.invoice.repository.VendorRepository;

@RestController
@RequestMapping("/api/vendors")
public class VendorController {
    private final VendorRepository vendorRepository;

    public VendorController(VendorRepository vendorRepository) {
        this.vendorRepository = vendorRepository;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public List<Vendor> list() {
        return vendorRepository.findAll();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','AP_EMPLOYEE')")
    public Vendor get(@PathVariable UUID id) {
        return vendorRepository.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Vendor not found"));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public Vendor create(@RequestBody Vendor vendor) {
        vendor.setId(null);
        if (vendor.getStatus() == null) vendor.setStatus("PENDING_APPROVAL");
        return vendorRepository.save(vendor);
    }

    @PatchMapping("/{id}/approve")
    @PreAuthorize("hasRole('ADMIN')")
    public Vendor approve(@PathVariable UUID id) {
        Vendor v = get(id);
        v.setStatus("APPROVED");
        v.setApprovedAt(OffsetDateTime.now());
        return vendorRepository.save(v);
    }

    @PatchMapping("/{id}/block")
    @PreAuthorize("hasRole('ADMIN')")
    public Vendor block(@PathVariable UUID id) {
        Vendor v = get(id);
        v.setStatus("BLOCKED");
        return vendorRepository.save(v);
    }

    @GetMapping("/me")
    @PreAuthorize("hasRole('VENDOR')")
    public Vendor myVendor(@org.springframework.security.core.annotation.AuthenticationPrincipal com.zamp.invoice.entity.User user) {
        if (user.getVendorId() == null) throw new ApiException(HttpStatus.BAD_REQUEST, "No vendor profile");
        return vendorRepository.findById(user.getVendorId()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Vendor not found"));
    }
}
