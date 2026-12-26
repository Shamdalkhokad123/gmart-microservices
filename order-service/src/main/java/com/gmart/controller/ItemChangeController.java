package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.service.ItemChangeService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Taking off or replacing single items while the store packs an order. */
@RestController
@RequestMapping("/orders/{orderId}/changes")
@PreAuthorize(Roles.CAN_MANAGE_STORE)
public class ItemChangeController {

    private final ItemChangeService changes;

    public ItemChangeController(ItemChangeService changes) {
        this.changes = changes;
    }

    @PostMapping("/preview")
    public ResponseEntity<ApiResponse<ItemChangeService.Preview>> preview(Authentication auth, @PathVariable Integer orderId,
                                                                          @RequestBody ItemChangeService.ChangeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("New bill", changes.preview(CurrentUser.of(auth), orderId, request)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ItemChangeService.Result>> change(Authentication auth, @PathVariable Integer orderId,
                                                                        @RequestBody ItemChangeService.ChangeRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Order changed", changes.change(CurrentUser.of(auth), orderId, request)));
    }
}
