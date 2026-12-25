package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.service.OrderMailer;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Service-to-service (X-Internal-Token): order-service asks for an email about an order. */
@RestController
public class InternalOrderEmailController {

    private final OrderMailer mailer;

    public InternalOrderEmailController(OrderMailer mailer) {
        this.mailer = mailer;
    }

    @PostMapping("/internal/order-emails")
    public ResponseEntity<ApiResponse<Boolean>> send(@RequestBody OrderMailer.OrderEmail email) {
        boolean queued = mailer.send(email);
        return ResponseEntity.ok(ApiResponse.success(queued ? "Queued" : "Not sent", queued));
    }
}
