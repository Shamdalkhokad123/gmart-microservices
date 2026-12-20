package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.service.RatingService;
import com.gmart.web.BusinessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/ratings")
public class RatingController {

    private final RatingService ratings;

    public RatingController(RatingService ratings) {
        this.ratings = ratings;
    }

    @PostMapping("/orders/{orderId}")
    public ResponseEntity<ApiResponse<RatingService.OrderRatingBundle>> submit(
            Authentication auth,
            @PathVariable Integer orderId,
            @RequestBody RatingService.SubmitRatingRequest req) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Thank you for your rating!",
                    ratings.submit(CurrentUser.of(auth), orderId, req)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/orders/{orderId}")
    public ResponseEntity<ApiResponse<RatingService.OrderRatingBundle>> forOrder(
            Authentication auth, @PathVariable Integer orderId) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Order ratings",
                    ratings.getForOrder(CurrentUser.of(auth), orderId)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/products/summary")
    public ResponseEntity<ApiResponse<Map<Integer, RatingService.Summary>>> productSummary() {
        return ResponseEntity.ok(ApiResponse.success("Product ratings", ratings.productSummaries()));
    }

    @GetMapping("/products/{productId}")
    public ResponseEntity<ApiResponse<RatingService.ProductReviewsResponse>> productReviews(
            @PathVariable Integer productId) {
        return ResponseEntity.ok(ApiResponse.success("Product reviews", ratings.productReviews(productId)));
    }

    @GetMapping("/stores/summary")
    public ResponseEntity<ApiResponse<Map<Integer, RatingService.Summary>>> storeSummary() {
        return ResponseEntity.ok(ApiResponse.success("Store ratings", ratings.storeSummaries()));
    }

    @GetMapping("/riders/me")
    @PreAuthorize("hasAuthority('ROLE_RIDER')")
    public ResponseEntity<ApiResponse<RatingService.RiderSummaryResponse>> riderMe(Authentication auth) {
        try {
            return ResponseEntity.ok(ApiResponse.success("My ratings", ratings.riderMe(CurrentUser.of(auth))));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/riders/summary")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<Map<String, RatingService.Summary>>> riderSummary(Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Rider ratings", ratings.riderSummaries(CurrentUser.of(auth))));
    }

    @GetMapping("/manage")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<RatingService.ManageRatingsResponse>> manage(Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Ratings overview", ratings.manage(CurrentUser.of(auth))));
    }
}
