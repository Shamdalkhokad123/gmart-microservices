package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.CouponEntity;
import com.gmart.entity.PricingSettings;
import com.gmart.service.PricingService;
import com.gmart.web.BusinessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Public list of active offers & fee rules, plus Super Admin CRUD for dynamic coupons & fees. */
@RestController
@RequestMapping("/coupons")
public class CouponController {

    private final PricingService pricingService;
    private final com.gmart.service.OrderService orderService;

    public CouponController(PricingService pricingService, com.gmart.service.OrderService orderService) {
        this.pricingService = pricingService;
        this.orderService = orderService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<PricingService.Coupon>>> list() {
        return ResponseEntity.ok(ApiResponse.success("Coupons", pricingService.getCoupons()));
    }

    @GetMapping("/store-info")
    public ResponseEntity<ApiResponse<Map<String, Object>>> storeInfo() {
        PricingSettings s = pricingService.getSettings();
        return ResponseEntity.ok(ApiResponse.success("Store info", Map.of(
                "freeDeliveryThreshold", s.getFreeDeliveryThreshold(),
                "deliveryFee", s.getDeliveryFee(),
                "handlingFee", s.getHandlingFee(),
                "deliveryMinutes", orderService.getPromisedMinutes())));
    }

    // --- Super Admin management ---

    @GetMapping("/manage")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<List<CouponEntity>>> manage() {
        return ResponseEntity.ok(ApiResponse.success("All coupons", pricingService.getAllCouponEntities()));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<CouponEntity>> create(@RequestBody PricingService.CouponInput in) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Coupon created", pricingService.createCoupon(in)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<CouponEntity>> update(@PathVariable Long id,
                                                            @RequestBody PricingService.CouponInput in) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Coupon updated", pricingService.updateCoupon(id, in)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        try {
            pricingService.deleteCoupon(id);
            return ResponseEntity.ok(ApiResponse.success("Coupon deleted"));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/settings")
    @PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
    public ResponseEntity<ApiResponse<PricingSettings>> updateSettings(Authentication auth,
                                                                       @RequestBody PricingService.SettingsInput in) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Fee settings updated",
                    pricingService.updateSettings(auth.getName(), in)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }
}
