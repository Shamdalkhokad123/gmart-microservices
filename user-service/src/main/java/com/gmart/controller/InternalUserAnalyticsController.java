package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** Service-to-service read-only user counts API (X-Internal-Token). Returns aggregates only (no PII). */
@RestController
@RequestMapping("/internal/analytics")
public class InternalUserAnalyticsController {

    private final UserRepository userRepository;

    public InternalUserAnalyticsController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @GetMapping("/users")
    public ResponseEntity<ApiResponse<Map<String, Object>>> userAnalytics() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalUsers", userRepository.count());
        result.put("customerCount", userRepository.countByRole(Roles.CUSTOMER));
        result.put("storeOwnerCount", userRepository.countByRole(Roles.STORE_OWNER));
        result.put("staffCount", userRepository.countByRole(Roles.STAFF));
        result.put("riderCount", userRepository.countByRole(Roles.RIDER));
        result.put("superAdminCount", userRepository.countByRole(Roles.SUPER_ADMIN));
        return ResponseEntity.ok(ApiResponse.success("User analytics", result));
    }
}
