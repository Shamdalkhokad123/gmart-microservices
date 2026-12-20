package com.gmart.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.dto.AssistantDtos.ChatRequest;
import com.gmart.dto.AssistantDtos.ChatResponse;
import com.gmart.entity.AssistantAuditLog;
import com.gmart.entity.AssistantConversation;
import com.gmart.entity.AssistantMessage;
import com.gmart.llm.GeminiLlmClient;
import com.gmart.llm.LocalSmartResponder;
import com.gmart.repository.AssistantAuditLogRepository;
import com.gmart.repository.AssistantConversationRepository;
import com.gmart.repository.AssistantMessageRepository;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AssistantServiceTest {

    @Test
    void intentAnalyzerHandlesFollowUpComparisonAndActionGuard() {
        LocalDate today = LocalDate.of(2026, 12, 20);
        IntentAnalyzer.Analysis first = IntentAnalyzer.analyze("Show my sales this month", null, today);
        assertEquals(IntentAnalyzer.Mode.ANALYST, first.mode());
        assertTrue(first.hasTopic("revenue"));
        assertEquals(LocalDate.of(2026, 12, 1), first.period().from());

        IntentAnalyzer.Analysis followUp = IntentAnalyzer.analyze("Compare with last month", "Show my sales this month", today);
        assertEquals(IntentAnalyzer.Mode.ANALYST, followUp.mode());
        assertTrue(followUp.hasTopic("revenue"));
        assertTrue(followUp.period().explicitComparison());
        assertEquals(LocalDate.of(2026, 11, 1), followUp.period().prevFrom());

        IntentAnalyzer.Analysis action = IntentAnalyzer.analyze("Suspend store A", null, today);
        assertTrue(action.actionRequested());
        assertEquals(IntentAnalyzer.Mode.GUIDE, action.mode());
    }

    @Test
    void guideFiltersContentByRole() {
        GuideKnowledgeBase kb = new GuideKnowledgeBase();
        CurrentUser customer = new CurrentUser("john_doe", Roles.CUSTOMER, null);
        CurrentUser admin = new CurrentUser("admin", Roles.SUPER_ADMIN, null);

        assertTrue(kb.findRelevant(customer, "how to approve a store and commission", "/").stream()
                .noneMatch(e -> e.id().equals("admin-stores")));
        assertTrue(kb.findRelevant(admin, "how to approve a store and commission", "/admin/stores").stream()
                .anyMatch(e -> e.id().equals("admin-stores")));
    }

    @Test
    void chatFallsBackToLocalResponderAndPersistsAuditLog() {
        AssistantConversationRepository convRepo = mock(AssistantConversationRepository.class);
        AssistantMessageRepository msgRepo = mock(AssistantMessageRepository.class);
        AssistantAuditLogRepository auditRepo = mock(AssistantAuditLogRepository.class);
        BusinessAnalyticsService analytics = mock(BusinessAnalyticsService.class);
        GeminiLlmClient gemini = mock(GeminiLlmClient.class);

        when(gemini.isConfigured()).thenReturn(false);
        when(convRepo.save(any(AssistantConversation.class))).thenAnswer(inv -> {
            AssistantConversation c = inv.getArgument(0);
            setField(c, "id", 1L);
            return c;
        });
        when(msgRepo.findByConversationIdOrderByCreatedAtAscIdAsc(1L)).thenReturn(List.of());
        when(msgRepo.save(any(AssistantMessage.class))).thenAnswer(inv -> inv.getArgument(0));
        when(auditRepo.save(any(AssistantAuditLog.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> orders = new LinkedHashMap<>();
        orders.put("totalOrders", 12L);
        orders.put("deliveredOrders", 10L);
        orders.put("pendingOrders", 1L);
        orders.put("cancelledOrders", 1L);
        orders.put("cancellationRatePercent", 8.3);
        orders.put("revenue", new BigDecimal("2500.00"));
        orders.put("averageOrderValue", new BigDecimal("227.27"));
        orders.put("commissionEarned", new BigDecimal("250.00"));
        orders.put("paidAmount", new BigDecimal("2000.00"));
        orders.put("pendingCodAmount", new BigDecimal("500.00"));
        orders.put("refundedAmount", BigDecimal.ZERO);
        orders.put("prevRevenue", new BigDecimal("2000.00"));
        orders.put("prevOrders", 10L);
        orders.put("revenueGrowthPercent", new BigDecimal("25.0"));
        orders.put("orderGrowthPercent", new BigDecimal("20.0"));

        when(analytics.gather(any(), any())).thenReturn(new BusinessAnalyticsService.AnalyticsSnapshot(
                orders, null, null, null, null, List.of(), List.of(), List.of(), List.of("order.analytics")));

        AssistantService svc = new AssistantService(
                convRepo, msgRepo, auditRepo, analytics, new GuideKnowledgeBase(),
                gemini, new LocalSmartResponder(), new ObjectMapper());

        ChatResponse res = svc.chat(new CurrentUser("admin", Roles.SUPER_ADMIN, null),
                new ChatRequest("Compare this month sales vs last month", null, "/admin"));

        assertEquals("local-analytics", res.provider());
        assertEquals("ANALYST", res.mode());
        assertTrue(res.reply().contains("2,500.00"));
        assertTrue(res.reply().contains("+25.0%"));
        verify(auditRepo, times(1)).save(any(AssistantAuditLog.class));
        verify(msgRepo, times(2)).save(any(AssistantMessage.class));
    }

    private static void setField(Object target, String name, Object val) {
        try {
            var f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, val);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
