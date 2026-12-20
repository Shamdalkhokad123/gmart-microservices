package com.gmart.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.dto.AssistantDtos.ActionExecutionResponse;
import com.gmart.dto.AssistantDtos.PendingActionDto;
import com.gmart.entity.AssistantAuditLog;
import com.gmart.entity.AssistantPendingAction;
import com.gmart.repository.AssistantAuditLogRepository;
import com.gmart.repository.AssistantPendingActionRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Phase 2 AI Action Agent executor.
 *
 * Security model:
 * - Every write action creates a server-side PENDING confirmation token (10-minute TTL).
 * - Role checks run BEFORE creating a pending action AND again when executing it.
 * - Execution forwards the USER'S OWN Bearer JWT to the target microservice, so downstream
 *   services independently enforce RBAC and store ownership — the assistant never escalates privileges.
 */
@Service
public class ActionExecutorService {

    private static final Logger log = LoggerFactory.getLogger(ActionExecutorService.class);
    private static final Duration ACTION_TTL = Duration.ofMinutes(10);

    private final AssistantPendingActionRepository pendingRepo;
    private final AssistantAuditLogRepository auditRepo;
    private final ObjectMapper objectMapper;
    private final RestClient http;
    private final String catalogUrl;
    private final String orderUrl;
    private final String storeUrl;

    public ActionExecutorService(
            AssistantPendingActionRepository pendingRepo,
            AssistantAuditLogRepository auditRepo,
            ObjectMapper objectMapper,
            @Value("${gmart.services.catalog-url}") String catalogUrl,
            @Value("${gmart.services.order-url}") String orderUrl,
            @Value("${gmart.services.store-url}") String storeUrl) {
        this.pendingRepo = pendingRepo;
        this.auditRepo = auditRepo;
        this.objectMapper = objectMapper;
        this.catalogUrl = stripSlash(catalogUrl);
        this.orderUrl = stripSlash(orderUrl);
        this.storeUrl = stripSlash(storeUrl);
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(4));
        f.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().requestFactory(f).build();
    }

    public record ProposalResult(boolean allowed, String reply, PendingActionDto pendingAction) {
    }

    @Transactional
    public ProposalResult propose(CurrentUser user, Long conversationId, ActionParser.ParsedAction parsed, String bearerHeader) {
        if (parsed.missingInfoHint() != null) {
            return new ProposalResult(true, parsed.missingInfoHint(), null);
        }

        // Strict RBAC check before touching anything
        String denied = checkPermission(user, parsed.type());
        if (denied != null) {
            return new ProposalResult(false, denied, null);
        }

        try {
            return switch (parsed.type()) {
                case UPDATE_STOCK -> proposeProductChange(user, conversationId, parsed, bearerHeader, false);
                case UPDATE_PRICE -> proposeProductChange(user, conversationId, parsed, bearerHeader, true);
                case SET_STORE_OPEN -> proposeStoreOpen(user, conversationId, parsed, bearerHeader);
                case UPDATE_ORDER_STATUS -> createPending(user, conversationId, parsed.type().name(),
                        "Update order #" + parsed.targetId() + " to " + parsed.textValue(),
                        "Move order #" + parsed.targetId() + " to status **" + parsed.textValue() + "**.",
                        "Order #" + parsed.targetId(),
                        AssistantPendingAction.Tone.PRIMARY,
                        Map.of("orderId", parsed.targetId(), "status", parsed.textValue()));
                case CANCEL_ORDER -> createPending(user, conversationId, parsed.type().name(),
                        "Cancel order #" + parsed.targetId(),
                        "Cancel order #" + parsed.targetId() + ". If paid online, Razorpay will automatically initiate a full refund.",
                        "Order #" + parsed.targetId(),
                        AssistantPendingAction.Tone.DANGER,
                        Map.of("orderId", parsed.targetId()));
                case CREATE_CATEGORY -> createPending(user, conversationId, parsed.type().name(),
                        "Create category: " + parsed.targetName(),
                        "Add a new product category named \"" + parsed.targetName() + "\" to the GMart catalog.",
                        parsed.targetName(),
                        AssistantPendingAction.Tone.PRIMARY,
                        Map.of("categoryName", parsed.targetName(), "categoryDesc", parsed.targetName() + " essentials on GMart"));
                case APPROVE_STORE -> createPending(user, conversationId, parsed.type().name(),
                        "Approve store #" + parsed.targetId(),
                        "Approve store #" + parsed.targetId() + " with " + parsed.numericValue() + "% commission.",
                        "Store #" + parsed.targetId(),
                        AssistantPendingAction.Tone.PRIMARY,
                        Map.of("storeId", parsed.targetId(), "commissionPercent", parsed.numericValue()));
                case SUSPEND_STORE -> createPending(user, conversationId, parsed.type().name(),
                        "Suspend store #" + parsed.targetId(),
                        "Hide store #" + parsed.targetId() + " from customers and stop new orders. Reason: \"" + parsed.textValue() + "\".",
                        "Store #" + parsed.targetId(),
                        AssistantPendingAction.Tone.DANGER,
                        Map.of("storeId", parsed.targetId(), "note", parsed.textValue()));
                case UPDATE_STORE_COMMISSION -> createPending(user, conversationId, parsed.type().name(),
                        "Change commission for store #" + parsed.targetId(),
                        "Set platform commission for store #" + parsed.targetId() + " to " + parsed.numericValue() + "%.",
                        "Store #" + parsed.targetId(),
                        AssistantPendingAction.Tone.WARNING,
                        Map.of("storeId", parsed.targetId(), "commissionPercent", parsed.numericValue()));
            };
        } catch (BusinessException e) {
            return new ProposalResult(false, "I couldn't prepare that action: " + e.getMessage(), null);
        }
    }

    private ProposalResult proposeProductChange(CurrentUser user, Long conversationId, ActionParser.ParsedAction parsed,
                                                String bearerHeader, boolean isPrice) {
        String url = user.isSuperAdmin() && user.storeId() == null
                ? catalogUrl + "/products"
                : catalogUrl + "/products/manage";
        JsonNode data = getJson(url, bearerHeader).path("data");
        List<JsonNode> matches = new ArrayList<>();
        String needle = parsed.targetName().toLowerCase(Locale.ROOT);
        if (data.isArray()) {
            for (JsonNode p : data) {
                String name = p.path("productName").asText("");
                if (name.toLowerCase(Locale.ROOT).contains(needle)) matches.add(p);
            }
        }
        if (matches.isEmpty()) {
            return new ProposalResult(true, "I couldn't find a product matching \"" + parsed.targetName() + "\" in your store.", null);
        }
        if (matches.size() > 1) {
            // Try exact match first
            Optional<JsonNode> exact = matches.stream()
                    .filter(p -> p.path("productName").asText("").equalsIgnoreCase(parsed.targetName()))
                    .findFirst();
            if (exact.isPresent()) {
                matches = List.of(exact.get());
            } else {
                String names = matches.stream().limit(5).map(p -> p.path("productName").asText()).reduce((a, b) -> a + ", " + b).orElse("");
                return new ProposalResult(true, "I found multiple matching products (" + names + "). Please specify the exact product name.", null);
            }
        }

        JsonNode product = matches.get(0);
        int productId = product.path("productId").asInt();
        String productName = product.path("productName").asText();
        Map<String, Object> payload = objectMapper.convertValue(product, new TypeReference<>() {});
        payload.put("productId", productId);

        if (isPrice) {
            BigDecimal oldPrice = new BigDecimal(product.path("price").asText("0"));
            BigDecimal newPrice = parsed.numericValue();
            if (newPrice.signum() <= 0) return new ProposalResult(true, "Price must be greater than ₹0.", null);
            payload.put("price", newPrice);
            if (product.has("mrp") && !product.path("mrp").isNull()) {
                BigDecimal mrp = new BigDecimal(product.path("mrp").asText("0"));
                if (mrp.compareTo(newPrice) < 0) payload.put("mrp", newPrice);
            }
            return createPending(user, conversationId, "UPDATE_PRICE",
                    "Update price of " + productName,
                    "Change selling price of \"" + productName + "\" from ₹" + oldPrice + " to ₹" + newPrice + ".",
                    productName + " (#" + productId + ")",
                    AssistantPendingAction.Tone.WARNING,
                    payload);
        } else {
            int oldStock = product.path("stock").asInt(0);
            int newStock = parsed.numericValue().intValue();
            if (newStock < 0) return new ProposalResult(true, "Stock cannot be negative.", null);
            payload.put("stock", newStock);
            return createPending(user, conversationId, "UPDATE_STOCK",
                    "Update stock of " + productName,
                    "Change stock quantity of \"" + productName + "\" from " + oldStock + " to " + newStock + " units.",
                    productName + " (#" + productId + ")",
                    AssistantPendingAction.Tone.PRIMARY,
                    payload);
        }
    }

    private ProposalResult proposeStoreOpen(CurrentUser user, Long conversationId, ActionParser.ParsedAction parsed, String bearerHeader) {
        JsonNode store = getJson(storeUrl + "/stores/mine", bearerHeader).path("data");
        if (store.isMissingNode() || store.isNull()) {
            return new ProposalResult(false, "I couldn't find your store profile.", null);
        }
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("name", store.path("name").asText(""));
        form.put("description", store.path("description").asText(null));
        form.put("legalName", store.path("legalName").asText(null));
        form.put("phone", store.path("phone").asText(""));
        form.put("email", store.path("email").asText(null));
        form.put("address", store.path("address").asText(""));
        form.put("city", store.path("city").asText(""));
        form.put("pincode", store.path("pincode").asText(""));
        form.put("gstin", store.path("gstin").asText(null));
        form.put("fssai", store.path("fssai").asText(null));
        if (!store.path("latitude").isNull()) form.put("latitude", store.path("latitude").asDouble());
        if (!store.path("longitude").isNull()) form.put("longitude", store.path("longitude").asDouble());

        boolean open = Boolean.TRUE.equals(parsed.boolValue());
        String sName = store.path("name").asText("My store");
        return createPending(user, conversationId, "SET_STORE_OPEN",
                (open ? "Open " : "Close ") + sName,
                open ? "Reopen \"" + sName + "\" so customers can place orders again."
                        : "Pause \"" + sName + "\" — customers can still browse, but cannot place new orders.",
                sName,
                open ? AssistantPendingAction.Tone.PRIMARY : AssistantPendingAction.Tone.WARNING,
                Map.of("store", form, "open", open));
    }

    private ProposalResult createPending(CurrentUser user, Long conversationId, String type, String title,
                                         String summary, String targetLabel, AssistantPendingAction.Tone tone,
                                         Map<String, Object> payload) {
        try {
            AssistantPendingAction pa = new AssistantPendingAction();
            pa.setActionToken(UUID.randomUUID().toString());
            pa.setUsername(user.username());
            pa.setRole(user.role());
            pa.setStoreId(user.storeId());
            pa.setConversationId(conversationId);
            pa.setActionType(type);
            pa.setTitle(title);
            pa.setSummary(summary);
            pa.setTargetLabel(targetLabel);
            pa.setPayloadJson(objectMapper.writeValueAsString(payload));
            pa.setStatus(AssistantPendingAction.Status.PENDING);
            pa.setTone(tone);
            pa.setExpiresAt(Date.from(Instant.now().plus(ACTION_TTL)));
            pendingRepo.save(pa);
            String reply = "I've prepared this action for your confirmation. Review the details below and click **Confirm & Execute** to apply it (valid for 10 minutes).";
            return new ProposalResult(true, reply, toDto(pa));
        } catch (Exception e) {
            throw new BusinessException("Could not save pending action", 500);
        }
    }

    @Transactional
    public ActionExecutionResponse confirm(CurrentUser user, String token, String bearerHeader) {
        long start = System.currentTimeMillis();
        AssistantPendingAction pa = pendingRepo.findByActionTokenAndUsername(token, user.username())
                .orElseThrow(() -> new BusinessException("Action not found or does not belong to you", 404));

        if (pa.getStatus() != AssistantPendingAction.Status.PENDING) {
            throw new BusinessException("This action has already been " + pa.getStatus().name().toLowerCase(Locale.ROOT), 409);
        }
        if (pa.getExpiresAt().before(new Date())) {
            pa.setStatus(AssistantPendingAction.Status.EXPIRED);
            pendingRepo.save(pa);
            throw new BusinessException("This action confirmation has expired. Please ask again.", 410);
        }

        // Double-check role right before executing
        ActionParser.ActionType type = ActionParser.ActionType.valueOf(pa.getActionType());
        String denied = checkPermission(user, type);
        if (denied != null) {
            pa.setStatus(AssistantPendingAction.Status.FAILED);
            pa.setResultMessage(denied);
            pendingRepo.save(pa);
            audit(user, pa, start, false, denied);
            return new ActionExecutionResponse(token, pa.getStatus().name(), false, denied);
        }

        try {
            Map<String, Object> payload = objectMapper.readValue(pa.getPayloadJson(), new TypeReference<>() {});
            String msg = execute(type, payload, bearerHeader);
            pa.setStatus(AssistantPendingAction.Status.EXECUTED);
            pa.setResultMessage(truncate(msg, 490));
            pa.setExecutedAt(new Date());
            pendingRepo.save(pa);
            audit(user, pa, start, true, null);
            return new ActionExecutionResponse(token, pa.getStatus().name(), true, msg);
        } catch (Exception e) {
            String err = extractError(e);
            pa.setStatus(AssistantPendingAction.Status.FAILED);
            pa.setResultMessage(truncate(err, 490));
            pa.setExecutedAt(new Date());
            pendingRepo.save(pa);
            audit(user, pa, start, false, err);
            return new ActionExecutionResponse(token, pa.getStatus().name(), false, err);
        }
    }

    @Transactional
    public ActionExecutionResponse cancel(CurrentUser user, String token) {
        AssistantPendingAction pa = pendingRepo.findByActionTokenAndUsername(token, user.username())
                .orElseThrow(() -> new BusinessException("Action not found", 404));
        if (pa.getStatus() != AssistantPendingAction.Status.PENDING) {
            return new ActionExecutionResponse(token, pa.getStatus().name(), false,
                    "Action is already " + pa.getStatus().name().toLowerCase(Locale.ROOT));
        }
        pa.setStatus(AssistantPendingAction.Status.CANCELLED);
        pa.setResultMessage("Cancelled by user");
        pendingRepo.save(pa);
        return new ActionExecutionResponse(token, pa.getStatus().name(), true, "Action cancelled. No changes were made.");
    }

    private String execute(ActionParser.ActionType type, Map<String, Object> p, String bearerHeader) {
        return switch (type) {
            case UPDATE_STOCK, UPDATE_PRICE -> {
                int id = intOf(p.get("productId"));
                JsonNode res = send("PUT", catalogUrl + "/products/" + id, p, bearerHeader);
                String name = res.path("data").path("productName").asText("Product #" + id);
                yield type == ActionParser.ActionType.UPDATE_STOCK
                        ? "Updated stock of " + name + " to " + p.get("stock") + " units."
                        : "Updated price of " + name + " to ₹" + p.get("price") + ".";
            }
            case SET_STORE_OPEN -> {
                JsonNode res = send("PUT", storeUrl + "/stores/mine", p, bearerHeader);
                boolean open = Boolean.TRUE.equals(p.get("open"));
                String name = res.path("data").path("name").asText("Store");
                yield open ? name + " is now open for orders." : name + " is now closed (paused).";
            }
            case UPDATE_ORDER_STATUS -> {
                int orderId = intOf(p.get("orderId"));
                String status = String.valueOf(p.get("status"));
                send("PUT", orderUrl + "/orders/" + orderId + "/status", Map.of("status", status), bearerHeader);
                yield "Order #" + orderId + " updated to " + status + ".";
            }
            case CANCEL_ORDER -> {
                int orderId = intOf(p.get("orderId"));
                JsonNode res = send("POST", orderUrl + "/orders/" + orderId + "/cancel", Map.of(), bearerHeader);
                yield res.path("message").asText("Order #" + orderId + " cancelled.");
            }
            case CREATE_CATEGORY -> {
                JsonNode res = send("POST", catalogUrl + "/categories", p, bearerHeader);
                yield "Category \"" + res.path("data").path("categoryName").asText(String.valueOf(p.get("categoryName"))) + "\" created.";
            }
            case APPROVE_STORE -> {
                int storeId = intOf(p.get("storeId"));
                send("POST", storeUrl + "/stores/admin/" + storeId + "/approve",
                        Map.of("commissionPercent", p.get("commissionPercent")), bearerHeader);
                yield "Store #" + storeId + " approved (" + p.get("commissionPercent") + "% commission).";
            }
            case SUSPEND_STORE -> {
                int storeId = intOf(p.get("storeId"));
                send("POST", storeUrl + "/stores/admin/" + storeId + "/suspend",
                        Map.of("note", p.get("note")), bearerHeader);
                yield "Store #" + storeId + " suspended.";
            }
            case UPDATE_STORE_COMMISSION -> {
                int storeId = intOf(p.get("storeId"));
                send("PUT", storeUrl + "/stores/admin/" + storeId,
                        Map.of("commissionPercent", p.get("commissionPercent")), bearerHeader);
                yield "Commission for store #" + storeId + " updated to " + p.get("commissionPercent") + "%.";
            }
        };
    }

    private String checkPermission(CurrentUser user, ActionParser.ActionType type) {
        return switch (type) {
            case UPDATE_STOCK, UPDATE_PRICE, UPDATE_ORDER_STATUS ->
                    (user.isSuperAdmin() || user.isOwner() || user.isStaff()) ? null
                            : "Only store owners, staff, or super admins can perform this action.";
            case SET_STORE_OPEN ->
                    user.isOwner() ? null
                            : "Only a store owner can open or close their store.";
            case CANCEL_ORDER -> null; // downstream order-service enforces owner/customer/super-admin strictly
            case CREATE_CATEGORY, APPROVE_STORE, SUSPEND_STORE, UPDATE_STORE_COMMISSION ->
                    user.isSuperAdmin() ? null
                            : "Only a Super Admin can perform this platform action.";
        };
    }

    private JsonNode getJson(String url, String bearerHeader) {
        try {
            return http.get().uri(url)
                    .header("Authorization", bearerHeader)
                    .retrieve().body(JsonNode.class);
        } catch (RestClientResponseException e) {
            throw new BusinessException(extractError(e), e.getStatusCode().value());
        }
    }

    private JsonNode send(String method, String url, Object body, String bearerHeader) {
        var req = "PUT".equals(method) ? http.put().uri(url) : http.post().uri(url);
        return req.header("Authorization", bearerHeader)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve().body(JsonNode.class);
    }

    private void audit(CurrentUser user, AssistantPendingAction pa, long start, boolean ok, String err) {
        AssistantAuditLog logRow = new AssistantAuditLog();
        logRow.setUsername(user.username());
        logRow.setRole(user.role());
        logRow.setStoreId(user.storeId());
        logRow.setConversationId(pa.getConversationId());
        logRow.setIntent("ACTION");
        logRow.setTopics(pa.getActionType());
        logRow.setToolsUsed("action." + pa.getActionType().toLowerCase(Locale.ROOT));
        logRow.setProvider("action-agent");
        logRow.setLatencyMs((int) (System.currentTimeMillis() - start));
        logRow.setSuccess(ok);
        logRow.setErrorMessage(truncate(err, 490));
        auditRepo.save(logRow);
    }

    private String extractError(Exception e) {
        if (e instanceof RestClientResponseException r) {
            try {
                String msg = objectMapper.readTree(r.getResponseBodyAsString()).path("message").asText(null);
                if (msg != null && !msg.isBlank()) return msg;
            } catch (Exception ignored) {
            }
            return "Service returned HTTP " + r.getStatusCode().value();
        }
        return e.getMessage() == null ? "Action execution failed" : e.getMessage();
    }

    public static PendingActionDto toDto(AssistantPendingAction pa) {
        return new PendingActionDto(pa.getActionToken(), pa.getActionType(), pa.getTitle(),
                pa.getSummary(), pa.getTargetLabel(), pa.getTone().name(), pa.getStatus().name(),
                pa.getResultMessage(), pa.getExpiresAt());
    }

    private static int intOf(Object v) {
        return v instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(v));
    }

    private static String stripSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
