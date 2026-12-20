package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.dto.AssistantDtos.*;
import com.gmart.security.CurrentUser;
import com.gmart.service.AssistantService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Public API (via api-gateway /api/assistant/**). Every endpoint requires a valid JWT. */
@RestController
@RequestMapping("/assistant")
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @PostMapping("/chat")
    public ResponseEntity<ApiResponse<ChatResponse>> chat(
            Authentication authentication,
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody ChatRequest request) {
        ChatResponse response = assistantService.chat(CurrentUser.of(authentication), request, authorization);
        return ResponseEntity.ok(ApiResponse.success("Reply", response));
    }

    /** Phase 2: execute a previously proposed pending action using the caller's own JWT. */
    @PostMapping("/actions/{token}/confirm")
    public ResponseEntity<ApiResponse<ActionExecutionResponse>> confirmAction(
            Authentication authentication,
            @RequestHeader("Authorization") String authorization,
            @PathVariable String token) {
        ActionExecutionResponse res = assistantService.confirmAction(CurrentUser.of(authentication), token, authorization);
        return ResponseEntity.ok(ApiResponse.success(res.message(), res));
    }

    /** Phase 2: cancel a previously proposed pending action. */
    @PostMapping("/actions/{token}/cancel")
    public ResponseEntity<ApiResponse<ActionExecutionResponse>> cancelAction(
            Authentication authentication,
            @PathVariable String token) {
        ActionExecutionResponse res = assistantService.cancelAction(CurrentUser.of(authentication), token);
        return ResponseEntity.ok(ApiResponse.success(res.message(), res));
    }

    @GetMapping("/suggestions")
    public ResponseEntity<ApiResponse<List<String>>> suggestions(Authentication authentication,
                                                                 @RequestParam(required = false) String routeContext) {
        return ResponseEntity.ok(ApiResponse.success("Suggestions",
                assistantService.suggestions(CurrentUser.of(authentication), routeContext)));
    }

    @GetMapping("/status")
    public ResponseEntity<ApiResponse<StatusResponse>> status(Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success("Status",
                assistantService.status(CurrentUser.of(authentication))));
    }

    @GetMapping("/conversations")
    public ResponseEntity<ApiResponse<List<ConversationSummary>>> conversations(Authentication authentication) {
        return ResponseEntity.ok(ApiResponse.success("Conversations",
                assistantService.listConversations(CurrentUser.of(authentication))));
    }

    @GetMapping("/conversations/{id}")
    public ResponseEntity<ApiResponse<ConversationDetail>> conversation(Authentication authentication,
                                                                        @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success("Conversation",
                assistantService.getConversation(CurrentUser.of(authentication), id)));
    }

    @DeleteMapping("/conversations/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteConversation(Authentication authentication,
                                                                @PathVariable Long id) {
        assistantService.deleteConversation(CurrentUser.of(authentication), id);
        return ResponseEntity.ok(ApiResponse.success("Conversation deleted"));
    }
}
