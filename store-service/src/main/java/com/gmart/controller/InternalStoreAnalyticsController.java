package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.Store;
import com.gmart.repository.StoreRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Service-to-service read-only store analytics API (X-Internal-Token) used by assistant-service. */
@RestController
@RequestMapping("/internal/analytics")
public class InternalStoreAnalyticsController {

    private final StoreRepository storeRepository;

    public InternalStoreAnalyticsController(StoreRepository storeRepository) {
        this.storeRepository = storeRepository;
    }

    @GetMapping("/stores")
    public ResponseEntity<ApiResponse<Map<String, Object>>> storeAnalytics() {
        List<Store> all = storeRepository.findAllByOrderByCreatedAtDesc();
        long approved = all.stream().filter(s -> s.getStatus() == Store.Status.APPROVED).count();
        long pending = all.stream().filter(s -> s.getStatus() == Store.Status.PENDING).count();
        long rejected = all.stream().filter(s -> s.getStatus() == Store.Status.REJECTED).count();
        long suspended = all.stream().filter(s -> s.getStatus() == Store.Status.SUSPENDED).count();
        long open = all.stream().filter(s -> s.getStatus() == Store.Status.APPROVED && s.isOpen()).count();

        List<Map<String, Object>> summaries = all.stream().map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("name", s.getName());
            m.put("status", s.getStatus().name());
            m.put("open", s.isOpen());
            m.put("city", s.getCity());
            m.put("commissionPercent", s.getCommissionPercent());
            m.put("onlinePayments", s.isOnlinePayments());
            return m;
        }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalStores", all.size());
        result.put("approvedCount", approved);
        result.put("pendingCount", pending);
        result.put("rejectedCount", rejected);
        result.put("suspendedCount", suspended);
        result.put("openCount", open);
        result.put("stores", summaries);
        return ResponseEntity.ok(ApiResponse.success("Store analytics", result));
    }
}
