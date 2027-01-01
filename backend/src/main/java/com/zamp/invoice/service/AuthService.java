package com.zamp.invoice.service;

import com.zamp.invoice.dto.AuthDtos.*;
import com.zamp.invoice.exception.ApiException;
import com.zamp.invoice.model.Role;
import com.zamp.invoice.config.JwtService;
import com.zamp.invoice.entity.Vendor;
import com.zamp.invoice.repository.VendorRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.zamp.invoice.dto.AuthDtos;
import com.zamp.invoice.entity.User;
import com.zamp.invoice.repository.UserRepository;

@Service
public class AuthService {
    private final UserRepository userRepository;
    private final VendorRepository vendorRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, VendorRepository vendorRepository,
                       PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.vendorRepository = vendorRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse signup(SignupRequest req) {
        if (userRepository.existsByEmail(req.email())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Email already registered");
        }
        // Public signup is vendor-only. Admin/AP accounts are created by admins/seed.
        Role role = Role.VENDOR;
        if (req.role() != null && req.role() != Role.VENDOR) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only vendor signup is allowed");
        }

        Vendor vendor = null;
        if (req.vendorLegalName() == null || req.vendorLegalName().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Vendor legal name is required");
        }
        vendor = Vendor.builder()
                .legalName(req.vendorLegalName())
                .displayName(req.vendorLegalName())
                .gstin(req.vendorGstin())
                .emailDomain(req.vendorEmailDomain())
                .contactPhone(req.vendorContactPhone())
                .status("PENDING_APPROVAL")
                .build();
        vendor = vendorRepository.save(vendor);

        User user = User.builder()
                .name(req.name())
                .email(req.email().toLowerCase())
                .passwordHash(passwordEncoder.encode(req.password()))
                .role(role)
                .vendorId(vendor.getId())
                .active(true)
                .build();
        user = userRepository.save(user);

        // Do not issue a login token until admin approves the vendor.
        return new AuthResponse(null, user.getId(), user.getName(), user.getEmail(), user.getRole(), user.getVendorId());
    }

    public AuthResponse login(LoginRequest req) {
        User user = userRepository.findByEmail(req.email().toLowerCase())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));
        if (!user.isActive() || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }
        if (user.getRole() == Role.VENDOR && user.getVendorId() != null) {
            Vendor vendor = vendorRepository.findById(user.getVendorId())
                    .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Vendor profile not found"));
            if (!"APPROVED".equalsIgnoreCase(vendor.getStatus())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "Vendor account is pending admin approval");
            }
        }
        String token = jwtService.generateToken(user);
        return new AuthResponse(token, user.getId(), user.getName(), user.getEmail(), user.getRole(), user.getVendorId());
    }
}
