package com.gmart.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Date;
import java.util.List;

public final class AssistantDtos {

    public record ChatRequest(
            @NotBlank(message = "Message cannot be empty")
            @Size(max = 2000, message = "Message is too long (max 2000 characters)")
            String message,
            Long conversationId,
            String routeContext
    ) {
    }

    public record DataTable(
            String title,
            List<String> columns,
            List<List<String>> rows
    ) {
    }

    /** Single plotted point inside an inline chart (actual or projected estimate). */
    public record ChartPoint(
            String label,
            double value,
            boolean projected
    ) {
        public ChartPoint(String label, double value) {
            this(label, value, false);
        }
    }

    /** Zero-dependency chart payload rendered as inline SVG inside the Angular chat panel. */
    public record ChartData(
            String title,
            String type,      // "bar" | "line" | "donut"
            String unit,      // "INR" | "COUNT" | "PCT"
            String subtitle,
            List<ChartPoint> points
    ) {
    }

    /** Phase 2: server-side action proposal awaiting explicit user confirmation. */
    public record PendingActionDto(
            String actionToken,
            String actionType,
            String title,
            String summary,
            String targetLabel,
            String tone,
            String status,
            String resultMessage,
            Date expiresAt
    ) {
    }

    public record ChatResponse(
            Long conversationId,
            String title,
            String reply,
            String mode,
            String provider,
            String periodLabel,
            List<DataTable> tables,
            List<ChartData> charts,
            List<String> suggestions,
            List<String> warnings,
            List<String> toolsUsed,
            PendingActionDto pendingAction
    ) {
        public ChatResponse(Long conversationId, String title, String reply, String mode,
                            String provider, String periodLabel, List<DataTable> tables,
                            List<String> suggestions, List<String> warnings,
                            List<String> toolsUsed, PendingActionDto pendingAction) {
            this(conversationId, title, reply, mode, provider, periodLabel, tables,
                    List.of(), suggestions, warnings, toolsUsed, pendingAction);
        }
    }

    public record ActionExecutionResponse(
            String actionToken,
            String status,
            boolean success,
            String message
    ) {
    }

    public record ConversationSummary(
            Long id,
            String title,
            Date updatedAt
    ) {
    }

    public record MessageDto(
            Long id,
            String sender,
            String content,
            String mode,
            String provider,
            List<DataTable> tables,
            List<ChartData> charts,
            List<String> warnings,
            PendingActionDto pendingAction,
            Date createdAt
    ) {
        public MessageDto(Long id, String sender, String content, String mode, String provider,
                          List<DataTable> tables, List<String> warnings,
                          PendingActionDto pendingAction, Date createdAt) {
            this(id, sender, content, mode, provider, tables, List.of(), warnings, pendingAction, createdAt);
        }
    }

    public record ConversationDetail(
            Long id,
            String title,
            Date updatedAt,
            List<MessageDto> messages
    ) {
    }

    public record StatusResponse(
            String llmProvider,
            String geminiModel,
            boolean geminiConfigured,
            String phase,
            String role
    ) {
    }

    private AssistantDtos() {
    }
}
