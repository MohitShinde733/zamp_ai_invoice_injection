package com.zamp.invoice.admin;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final AdminResetService resetService;

    public AdminController(AdminResetService resetService) {
        this.resetService = resetService;
    }

    @PostMapping("/reset-database")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> resetDatabase() {
        return resetService.resetAndReseedPurchaseOrders();
    }
}
