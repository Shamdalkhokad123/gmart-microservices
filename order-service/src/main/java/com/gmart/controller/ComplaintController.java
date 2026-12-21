package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.dto.PageResponse;
import com.gmart.entity.OrderComplaint;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.service.ComplaintService;
import com.gmart.web.BusinessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/complaints")
public class ComplaintController {

    private final ComplaintService complaints;

    public ComplaintController(ComplaintService complaints) {
        this.complaints = complaints;
    }

    @PostMapping("/orders/{orderId}")
    public ResponseEntity<ApiResponse<OrderComplaint>> create(
            Authentication auth,
            @PathVariable Integer orderId,
            @RequestBody ComplaintService.CreateComplaintRequest req) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Complaint submitted",
                    complaints.create(CurrentUser.of(auth), orderId, req)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/my")
    public ResponseEntity<ApiResponse<List<OrderComplaint>>> my(Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("My complaints",
                complaints.myComplaints(CurrentUser.of(auth))));
    }

    @GetMapping("/orders/{orderId}")
    public ResponseEntity<ApiResponse<List<OrderComplaint>>> forOrder(
            Authentication auth, @PathVariable Integer orderId) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Order complaints",
                    complaints.forOrder(CurrentUser.of(auth), orderId)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @GetMapping("/manage")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<List<OrderComplaint>>> manage(
            Authentication auth,
            @RequestParam(required = false) OrderComplaint.Status status) {
        return ResponseEntity.ok(ApiResponse.success("Complaints",
                complaints.manage(CurrentUser.of(auth), status)));
    }

    @GetMapping("/manage/paged")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<PageResponse<OrderComplaint>>> managePaged(
            Authentication auth,
            @RequestParam(required = false) OrderComplaint.Status status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        return ResponseEntity.ok(ApiResponse.success("Complaints",
                complaints.managePaged(CurrentUser.of(auth), status, search, page, size)));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<OrderComplaint>> updateStatus(
            Authentication auth,
            @PathVariable Long id,
            @RequestBody ComplaintService.UpdateComplaintStatusRequest req) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Complaint updated",
                    complaints.updateStatus(CurrentUser.of(auth), id, req)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }
}
