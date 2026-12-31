package com.zamp.invoice.auth.dto;

import com.zamp.invoice.common.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public class AuthDtos {
    public record SignupRequest(@NotBlank String name, @Email @NotBlank String email,
                                @NotBlank String password, @NotNull Role role,
                                String vendorLegalName, String vendorGstin, String vendorEmailDomain, String vendorContactPhone) {}
    public record LoginRequest(@Email @NotBlank String email, @NotBlank String password) {}
    public record AuthResponse(String token, UUID userId, String name, String email, Role role, UUID vendorId) {}
    public record MeResponse(UUID userId, String name, String email, Role role, UUID vendorId) {}
}
