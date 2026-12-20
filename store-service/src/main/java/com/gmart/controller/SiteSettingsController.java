package com.gmart.controller;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.dto.ApiResponse;
import com.gmart.entity.SiteSettings;
import com.gmart.repository.SiteSettingsRepository;
import com.gmart.web.BusinessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Admin-configurable footer & site display settings.
 * GET /api/stores/site-settings is public so guests and logged-in users see live settings.
 * PUT /api/stores/admin/site-settings is strictly ROLE_SUPER_ADMIN.
 */
@RestController
@RequestMapping("/stores")
public class SiteSettingsController {

    private static final int SINGLETON_ID = 1;
    private static final int MAX_JSON_BYTES = 32768;

    private final SiteSettingsRepository repository;
    private final ObjectMapper objectMapper;

    public SiteSettingsController(SiteSettingsRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/site-settings")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getSettings() {
        SiteSettings row = repository.findById(SINGLETON_ID).orElse(null);
        Map<String, Object> config = new LinkedHashMap<>();
        if (row != null && row.getConfigJson() != null && !row.getConfigJson().isBlank()) {
            try {
                config = objectMapper.readValue(row.getConfigJson(), new TypeReference<>() {});
            } catch (Exception ignored) {
                config = new LinkedHashMap<>();
            }
        }
        Map<String, Object> out = new LinkedHashMap<>(config);
        if (row != null) {
            out.put("updatedAt", row.getUpdatedAt());
            out.put("updatedBy", row.getUpdatedBy());
        }
        return ResponseEntity.ok(ApiResponse.success("Site settings", out));
    }

    @PutMapping("/admin/site-settings")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateSettings(
            Authentication auth,
            @RequestBody Map<String, Object> payload) {
        if (payload == null) {
            throw new BusinessException("Settings payload cannot be empty", 400);
        }
        Map<String, Object> clean = new LinkedHashMap<>(payload);
        clean.remove("updatedAt");
        clean.remove("updatedBy");

        String json;
        try {
            json = objectMapper.writeValueAsString(clean);
        } catch (Exception e) {
            throw new BusinessException("Invalid settings JSON", 400);
        }
        if (json.length() > MAX_JSON_BYTES) {
            throw new BusinessException("Settings payload is too large", 400);
        }

        SiteSettings row = repository.findById(SINGLETON_ID).orElseGet(SiteSettings::new);
        row.setId(SINGLETON_ID);
        row.setConfigJson(json);
        row.setUpdatedAt(new Date());
        row.setUpdatedBy(auth != null ? auth.getName() : "admin");
        repository.save(row);

        Map<String, Object> out = new LinkedHashMap<>(clean);
        out.put("updatedAt", row.getUpdatedAt());
        out.put("updatedBy", row.getUpdatedBy());
        return ResponseEntity.ok(ApiResponse.success("Footer & site settings saved", out));
    }
}
