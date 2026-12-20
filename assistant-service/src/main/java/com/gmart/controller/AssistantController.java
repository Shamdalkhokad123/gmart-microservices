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
    public ResponseEntity<ApiResponse<ChatResponse>> chat(Authentication authentication,
                                                          @Valid @RequestBody ChatRequest request) {
        ChatResponse response = assistantService.chat(CurrentUser.of(authentication), request);
        return ResponseEntity.ok(ApiResponse.success("Reply", response));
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
