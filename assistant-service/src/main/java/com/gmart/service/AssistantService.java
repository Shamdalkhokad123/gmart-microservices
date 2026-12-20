package com.gmart.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.dto.AssistantDtos.*;
import com.gmart.entity.AssistantAuditLog;
import com.gmart.entity.AssistantConversation;
import com.gmart.entity.AssistantMessage;
import com.gmart.llm.GeminiLlmClient;
import com.gmart.llm.LlmClient;
import com.gmart.llm.LocalSmartResponder;
import com.gmart.repository.AssistantAuditLogRepository;
import com.gmart.repository.AssistantConversationRepository;
import com.gmart.repository.AssistantMessageRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/**
 * Main orchestrator for GMart AI Business Assistant (Phase 1):
 * - Detects intent/topics/date period & follow-up context
 * - Fetches strictly role-scoped live analytics & matching guide entries
 * - Calls Gemini (when configured) or falls back to LocalSmartResponder
 * - Persists conversation messages & audit logs in gmart_assistant_db
 */
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private final AssistantConversationRepository conversationRepo;
    private final AssistantMessageRepository messageRepo;
    private final AssistantAuditLogRepository auditRepo;
    private final BusinessAnalyticsService analyticsService;
    private final GuideKnowledgeBase guideKb;
    private final GeminiLlmClient geminiClient;
    private final LocalSmartResponder localResponder;
    private final ObjectMapper objectMapper;

    public AssistantService(AssistantConversationRepository conversationRepo,
                            AssistantMessageRepository messageRepo,
                            AssistantAuditLogRepository auditRepo,
                            BusinessAnalyticsService analyticsService,
                            GuideKnowledgeBase guideKb,
                            GeminiLlmClient geminiClient,
                            LocalSmartResponder localResponder,
                            ObjectMapper objectMapper) {
        this.conversationRepo = conversationRepo;
        this.messageRepo = messageRepo;
        this.auditRepo = auditRepo;
        this.analyticsService = analyticsService;
        this.guideKb = guideKb;
        this.geminiClient = geminiClient;
        this.localResponder = localResponder;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ChatResponse chat(CurrentUser user, ChatRequest request) {
        long start = System.currentTimeMillis();
        AssistantConversation conv = resolveOrCreateConversation(user, request);
        List<AssistantMessage> existing = messageRepo.findByConversationIdOrderByCreatedAtAscIdAsc(conv.getId());

        String prevUserMsg = existing.stream()
                .filter(m -> m.getSender() == AssistantMessage.Sender.USER)
                .reduce((a, b) -> b)
                .map(AssistantMessage::getContent)
                .orElse(null);

        IntentAnalyzer.Analysis analysis = IntentAnalyzer.analyze(request.message(), prevUserMsg, LocalDate.now());

        // Persist user message
        AssistantMessage userMsg = new AssistantMessage();
        userMsg.setConversationId(conv.getId());
        userMsg.setSender(AssistantMessage.Sender.USER);
        userMsg.setContent(request.message().trim());
        userMsg.setMode(analysis.mode().name());
        messageRepo.save(userMsg);

        BusinessAnalyticsService.AnalyticsSnapshot snapshot = null;
        List<GuideKnowledgeBase.GuideEntry> guides = guideKb.findRelevant(user, request.message(), request.routeContext());
        List<DataTable> tables = List.of();
        List<String> warnings = new ArrayList<>();
        List<String> toolsUsed = new ArrayList<>();

        if (analysis.mode() == IntentAnalyzer.Mode.ANALYST || analysis.mode() == IntentAnalyzer.Mode.HYBRID) {
            snapshot = analyticsService.gather(user, analysis);
            tables = snapshot.tables();
            warnings.addAll(snapshot.warnings());
            toolsUsed.addAll(snapshot.toolsUsed());
        }

        String actionNote = analysis.actionRequested() ? guideKb.describePhase1ActionLimit(user, request.message()) : null;
        String provider;
        String reply;
        boolean success = true;
        String errorMessage = null;

        if (geminiClient.isConfigured() && analysis.mode() != IntentAnalyzer.Mode.GENERAL) {
            try {
                List<LlmClient.ChatTurn> history = existing.stream()
                        .skip(Math.max(0, existing.size() - 6))
                        .map(m -> new LlmClient.ChatTurn(m.getSender().name(), m.getContent()))
                        .toList();
                String systemPrompt = buildSystemPrompt(user, request.routeContext());
                String groundedPrompt = buildGroundedPrompt(user, analysis, snapshot, guides, actionNote);
                reply = geminiClient.generate(systemPrompt, history, groundedPrompt);
                provider = geminiClient.providerName();
            } catch (Exception e) {
                log.warn("Gemini call failed, falling back to local responder: {}", e.getMessage());
                errorMessage = truncate(e.getMessage(), 450);
                warnings.add("Gemini was temporarily unavailable; answered with live GMart analytics directly.");
                reply = localResponder.respond(user, analysis, snapshot, guides, actionNote);
                provider = "local-fallback";
            }
        } else {
            reply = localResponder.respond(user, analysis, snapshot, guides, actionNote);
            provider = "local-analytics";
        }

        // Persist assistant message
        AssistantMessage asstMsg = new AssistantMessage();
        asstMsg.setConversationId(conv.getId());
        asstMsg.setSender(AssistantMessage.Sender.ASSISTANT);
        asstMsg.setContent(reply);
        asstMsg.setMode(analysis.mode().name());
        asstMsg.setProvider(provider);
        asstMsg.setMetadataJson(serializeMeta(tables, warnings));
        messageRepo.save(asstMsg);

        conv.setUpdatedAt(new Date());
        conversationRepo.save(conv);

        // Audit log
        AssistantAuditLog audit = new AssistantAuditLog();
        audit.setUsername(user.username());
        audit.setRole(user.role());
        audit.setStoreId(user.storeId());
        audit.setConversationId(conv.getId());
        audit.setIntent(analysis.mode().name());
        audit.setTopics(truncate(String.join(",", analysis.topics()), 250));
        audit.setToolsUsed(truncate(String.join(",", toolsUsed), 490));
        audit.setProvider(provider);
        audit.setLatencyMs((int) (System.currentTimeMillis() - start));
        audit.setSuccess(success);
        audit.setErrorMessage(errorMessage);
        auditRepo.save(audit);

        return new ChatResponse(
                conv.getId(),
                conv.getTitle(),
                reply,
                analysis.mode().name(),
                provider,
                analysis.period().label(),
                tables,
                guideKb.suggestionsFor(user, request.routeContext()),
                warnings,
                toolsUsed
        );
    }

    public List<ConversationSummary> listConversations(CurrentUser user) {
        return conversationRepo.findTop30ByUsernameOrderByUpdatedAtDesc(user.username()).stream()
                .map(c -> new ConversationSummary(c.getId(), c.getTitle(), c.getUpdatedAt()))
                .toList();
    }

    public ConversationDetail getConversation(CurrentUser user, Long id) {
        AssistantConversation conv = conversationRepo.findByIdAndUsername(id, user.username())
                .orElseThrow(() -> new BusinessException("Conversation not found", 404));
        List<MessageDto> msgs = messageRepo.findByConversationIdOrderByCreatedAtAscIdAsc(conv.getId()).stream()
                .map(this::toDto)
                .toList();
        return new ConversationDetail(conv.getId(), conv.getTitle(), conv.getUpdatedAt(), msgs);
    }

    @Transactional
    public void deleteConversation(CurrentUser user, Long id) {
        AssistantConversation conv = conversationRepo.findByIdAndUsername(id, user.username())
                .orElseThrow(() -> new BusinessException("Conversation not found", 404));
        conversationRepo.delete(conv);
    }

    public List<String> suggestions(CurrentUser user, String routeContext) {
        return guideKb.suggestionsFor(user, routeContext);
    }

    public StatusResponse status(CurrentUser user) {
        return new StatusResponse(
                geminiClient.isConfigured() ? geminiClient.providerName() : "local-analytics",
                geminiClient.getModel(),
                geminiClient.isConfigured(),
                "Phase 1 (Read-Only Analyst & Guide)",
                user.role()
        );
    }

    private AssistantConversation resolveOrCreateConversation(CurrentUser user, ChatRequest request) {
        if (request.conversationId() != null) {
            return conversationRepo.findByIdAndUsername(request.conversationId(), user.username())
                    .orElseThrow(() -> new BusinessException("Conversation not found", 404));
        }
        AssistantConversation conv = new AssistantConversation();
        conv.setUsername(user.username());
        conv.setRole(user.role());
        conv.setStoreId(user.storeId());
        conv.setTitle(truncate(request.message().trim().replaceAll("\\s+", " "), 80));
        return conversationRepo.save(conv);
    }

    private String buildSystemPrompt(CurrentUser user, String routeContext) {
        return """
                You are the GMart AI Business Assistant — an accurate, helpful business analyst and application guide.
                Current user role: %s. Store scope: %s. Current page route: %s.

                Strict rules:
                1. Use ONLY the live data and guide entries provided in the prompt. NEVER invent numbers, orders, stores, or features.
                2. Clearly separate Facts (from the data), Comparisons (vs previous period), and Recommendations (suggestions backed by the data).
                3. Respect role boundaries strictly — never speculate about data outside the user's scope or private customer details.
                4. You are currently in Phase 1 (read-only analyst & guide). Do NOT claim you executed a database/order/payment write action.
                5. Be concise, crisp, and format currency in Indian Rupees (₹).
                """.formatted(user.role(), user.storeId() == null ? "none/all per role" : user.storeId(),
                routeContext == null || routeContext.isBlank() ? "unknown" : routeContext);
    }

    private String buildGroundedPrompt(CurrentUser user, IntentAnalyzer.Analysis analysis,
                                       BusinessAnalyticsService.AnalyticsSnapshot snapshot,
                                       List<GuideKnowledgeBase.GuideEntry> guides,
                                       String actionNote) {
        StringBuilder sb = new StringBuilder();
        sb.append("User question: ").append(analysis.rawQuery()).append("\n");
        sb.append("Detected mode: ").append(analysis.mode()).append(" | Period: ").append(analysis.period().label()).append("\n");
        if (actionNote != null) {
            sb.append("Phase 1 policy note: ").append(actionNote).append("\n");
        }
        if (snapshot != null) {
            try {
                sb.append("\nGrounded live GMart data (JSON):\n")
                  .append(objectMapper.writeValueAsString(snapshot.toContextMap())).append("\n");
            } catch (Exception ignored) {
            }
        }
        if (!guides.isEmpty()) {
            sb.append("\nRelevant GMart guide entries:\n");
            for (GuideKnowledgeBase.GuideEntry g : guides) {
                sb.append("- ").append(g.title()).append(":\n").append(g.content()).append("\n");
            }
        }
        sb.append("\nWrite a clear, helpful Markdown reply for the ").append(user.role()).append(" user.");
        return sb.toString();
    }

    private String serializeMeta(List<DataTable> tables, List<String> warnings) {
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tables", tables);
            m.put("warnings", warnings);
            return objectMapper.writeValueAsString(m);
        } catch (Exception e) {
            return null;
        }
    }

    private MessageDto toDto(AssistantMessage m) {
        List<DataTable> tables = List.of();
        List<String> warnings = List.of();
        if (m.getMetadataJson() != null && !m.getMetadataJson().isBlank()) {
            try {
                Map<String, Object> meta = objectMapper.readValue(m.getMetadataJson(), new TypeReference<>() {});
                if (meta.get("tables") != null) {
                    tables = objectMapper.convertValue(meta.get("tables"), new TypeReference<>() {});
                }
                if (meta.get("warnings") != null) {
                    warnings = objectMapper.convertValue(meta.get("warnings"), new TypeReference<>() {});
                }
            } catch (Exception ignored) {
            }
        }
        return new MessageDto(m.getId(), m.getSender().name(), m.getContent(), m.getMode(), m.getProvider(), tables, warnings, m.getCreatedAt());
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
