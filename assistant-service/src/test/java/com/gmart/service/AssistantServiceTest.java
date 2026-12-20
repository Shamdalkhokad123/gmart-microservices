package com.gmart.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.dto.AssistantDtos.ActionExecutionResponse;
import com.gmart.dto.AssistantDtos.ChatRequest;
import com.gmart.dto.AssistantDtos.ChatResponse;
import com.gmart.entity.AssistantAuditLog;
import com.gmart.entity.AssistantConversation;
import com.gmart.entity.AssistantMessage;
import com.gmart.entity.AssistantPendingAction;
import com.gmart.llm.GeminiLlmClient;
import com.gmart.llm.LocalSmartResponder;
import com.gmart.repository.AssistantAuditLogRepository;
import com.gmart.repository.AssistantConversationRepository;
import com.gmart.repository.AssistantMessageRepository;
import com.gmart.repository.AssistantPendingActionRepository;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import org.junit.jupiter.api.Test;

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
    }

    @Test
    void actionParserExtractsEntitiesAndMissingInfoHints() {
        var stock = ActionParser.parse("Change stock of Strawberry to 50");
        assertNotNull(stock);
        assertEquals(ActionParser.ActionType.UPDATE_STOCK, stock.type());
        assertEquals("Strawberry", stock.targetName());
        assertEquals(new BigDecimal("50"), stock.numericValue());

        var price = ActionParser.parse("Update price of Shimla Apple to 160");
        assertNotNull(price);
        assertEquals(ActionParser.ActionType.UPDATE_PRICE, price.type());
        assertEquals("Shimla Apple", price.targetName());

        var closeStore = ActionParser.parse("Mark my store as closed");
        assertNotNull(closeStore);
        assertEquals(ActionParser.ActionType.SET_STORE_OPEN, closeStore.type());
        assertEquals(false, closeStore.boolValue());

        var suspendNoReason = ActionParser.parse("Suspend store #2");
        assertNotNull(suspendNoReason);
        assertNotNull(suspendNoReason.missingInfoHint());

        var suspendWithReason = ActionParser.parse("Suspend store #2 because compliance check");
        assertNotNull(suspendWithReason);
        assertNull(suspendWithReason.missingInfoHint());
        assertEquals(2, suspendWithReason.targetId());

        // Guide questions must NOT trigger write action parser
        assertNull(ActionParser.parse("How do I update product stock?"));
    }

    @Test
    void actionExecutorDeniesUnauthorizedRoleAndCancelsPendingAction() {
        AssistantPendingActionRepository pendingRepo = mock(AssistantPendingActionRepository.class);
        AssistantAuditLogRepository auditRepo = mock(AssistantAuditLogRepository.class);
        ActionExecutorService exec = new ActionExecutorService(
                pendingRepo, auditRepo, new ObjectMapper(),
                "http://localhost:8082/api", "http://localhost:8083/api", "http://localhost:8085/api");

        CurrentUser customer = new CurrentUser("john_doe", Roles.CUSTOMER, null);
        var denied = exec.propose(customer, 1L, ActionParser.parse("Suspend store #2 because test"), "Bearer x");
        assertFalse(denied.allowed());
        assertNull(denied.pendingAction());

        // Admin creates pending category action
        when(pendingRepo.save(any(AssistantPendingAction.class))).thenAnswer(inv -> inv.getArgument(0));
        CurrentUser admin = new CurrentUser("admin", Roles.SUPER_ADMIN, null);
        var prop = exec.propose(admin, 1L, ActionParser.parse("Create category Organic Honey"), "Bearer x");
        assertTrue(prop.allowed());
        assertNotNull(prop.pendingAction());
        assertEquals("PENDING", prop.pendingAction().status());

        // Cancel pending action
        AssistantPendingAction stored = new AssistantPendingAction();
        stored.setActionToken("tok-1");
        stored.setUsername("admin");
        stored.setStatus(AssistantPendingAction.Status.PENDING);
        when(pendingRepo.findByActionTokenAndUsername("tok-1", "admin")).thenReturn(Optional.of(stored));
        ActionExecutionResponse cancelled = exec.cancel(admin, "tok-1");
        assertTrue(cancelled.success());
        assertEquals("CANCELLED", cancelled.status());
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
        ActionExecutorService actionExec = mock(ActionExecutorService.class);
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
                actionExec, gemini, new LocalSmartResponder(), new ObjectMapper());

        ChatResponse res = svc.chat(new CurrentUser("admin", Roles.SUPER_ADMIN, null),
                new ChatRequest("Compare this month sales vs last month", null, "/admin"), "Bearer tok");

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
