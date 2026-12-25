package com.gmart.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.config.CacheConfig;
import com.gmart.entity.Product;
import com.gmart.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Auto-translates English product names into Hindi, Marathi, and Kannada using Google Gemini
 * so store owners only need to enter one name. Runs asynchronously after commit and never
 * blocks or fails product creation/updates when GEMINI_API_KEY is missing or unreachable.
 */
@Service
public class ProductTranslationService {

    private static final Logger log = LoggerFactory.getLogger(ProductTranslationService.class);

    private static final String SYSTEM_PROMPT = """
            You translate Indian grocery product names from English into everyday Hindi, Marathi, and Kannada.
            Return ONLY a JSON object with keys "hi", "mr", and "kn".
            Keep each translation short and natural (how customers search in India), without quotes or extra explanation.
            Preserve brand names or numbers where appropriate (e.g. "500 g", "Amul").
            """;

    private final String apiKey;
    private final String model;
    private final RestClient http;
    private final ObjectMapper objectMapper;
    private final ProductRepository products;
    private final CacheManager cacheManager;
    private final Executor translationExecutor;

    public ProductTranslationService(
            @Value("${gmart.translation.gemini.api-key:}") String apiKey,
            @Value("${gmart.translation.gemini.model:gemini-2.0-flash}") String model,
            @Value("${gmart.translation.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}") String baseUrl,
            @Value("${gmart.translation.gemini.timeout-seconds:15}") int timeoutSeconds,
            ObjectMapper objectMapper,
            ProductRepository products,
            CacheManager cacheManager,
            @Qualifier("translationExecutor") Executor translationExecutor) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "gemini-2.0-flash" : model.trim();
        this.objectMapper = objectMapper;
        this.products = products;
        this.cacheManager = cacheManager;
        this.translationExecutor = translationExecutor;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)));
        this.http = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    /**
     * Translates many new products, one after another in a single background task: a task each would
     * overflow the queue and hit the translation service's rate limit.
     */
    public void scheduleAllAfterCommit(List<Product> added) {
        if (!isConfigured() || added.isEmpty()) {
            return;
        }
        Map<Integer, String> names = new LinkedHashMap<>();
        added.forEach(p -> names.put(p.getProductId(), p.getProductName()));
        afterCommit(() -> names.forEach((id, name) -> translateAndSave(id, name, false)));
    }

    /** Schedules translation after the current transaction commits so the async thread sees the saved row. */
    public void scheduleAfterCommit(Integer productId, String englishName, boolean overwriteExisting) {
        if (!isConfigured() || productId == null || englishName == null || englishName.isBlank()) {
            return;
        }
        afterCommit(() -> translateAndSave(productId, englishName.trim(), overwriteExisting));
    }

    private void afterCommit(Runnable work) {
        Runnable task = () -> translationExecutor.execute(work);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    public void translateAndSave(Integer productId, String englishName, boolean overwriteExisting) {
        if (!isConfigured() || productId == null || englishName == null || englishName.isBlank()) {
            return;
        }
        try {
            Optional<LocalizedNames> translated = translate(englishName);
            if (translated.isEmpty()) return;
            applyTranslation(productId, englishName, translated.get(), overwriteExisting);
        } catch (Exception e) {
            log.warn("Auto-translation failed for product {} ('{}'): {}", productId, englishName, e.getMessage());
        }
    }

    /** Synchronously calls Gemini to translate an English product name into hi/mr/kn. */
    public Optional<LocalizedNames> translate(String englishName) {
        if (!isConfigured() || englishName == null || englishName.isBlank()) {
            return Optional.empty();
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("system_instruction", Map.of("parts", List.of(Map.of("text", SYSTEM_PROMPT))));
        body.put("contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", englishName.trim())))));
        body.put("generationConfig", Map.of(
                "temperature", 0.1,
                "maxOutputTokens", 200,
                "responseMimeType", "application/json"
        ));

        JsonNode response = http.post()
                .uri("/models/{model}:generateContent?key={key}", model, apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response == null) return Optional.empty();
        String raw = response.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
        return parseTranslations(raw);
    }

    void applyTranslation(Integer productId, String expectedEnglishName, LocalizedNames names, boolean overwriteExisting) {
        Optional<Product> found = products.findById(productId);
        if (found.isEmpty()) return;
        Product p = found.get();

        // Skip if the product was renamed while translation was in flight
        if (p.getProductName() == null || !p.getProductName().trim().equalsIgnoreCase(expectedEnglishName.trim())) {
            return;
        }

        boolean changed = false;
        if (names.hi() != null && (overwriteExisting || isBlank(p.getNameHi()))) {
            p.setNameHi(names.hi());
            changed = true;
        }
        if (names.mr() != null && (overwriteExisting || isBlank(p.getNameMr()))) {
            p.setNameMr(names.mr());
            changed = true;
        }
        if (names.kn() != null && (overwriteExisting || isBlank(p.getNameKn()))) {
            p.setNameKn(names.kn());
            changed = true;
        }

        if (changed) {
            products.save(p);
            evictProductCaches(productId);
            log.info("Auto-translated product {} ('{}') -> hi='{}', mr='{}', kn='{}'",
                    productId, expectedEnglishName, p.getNameHi(), p.getNameMr(), p.getNameKn());
        }
    }

    Optional<LocalizedNames> parseTranslations(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        String cleaned = stripCodeFence(raw);
        try {
            JsonNode node = objectMapper.readTree(cleaned);
            String hi = cleanValue(node.path("hi").asText(null));
            String mr = cleanValue(node.path("mr").asText(null));
            String kn = cleanValue(node.path("kn").asText(null));
            if (hi == null && mr == null && kn == null) return Optional.empty();
            return Optional.of(new LocalizedNames(hi, mr, kn));
        } catch (Exception e) {
            log.warn("Could not parse Gemini translation JSON: {}", cleaned);
            return Optional.empty();
        }
    }

    private void evictProductCaches(Integer productId) {
        if (cacheManager == null) return;
        Cache byId = cacheManager.getCache(CacheConfig.PRODUCT_BY_ID);
        if (byId != null) byId.evict(productId);
        Cache list = cacheManager.getCache(CacheConfig.PRODUCTS);
        if (list != null) list.clear();
        Cache byCat = cacheManager.getCache(CacheConfig.PRODUCTS_BY_CATEGORY);
        if (byCat != null) byCat.clear();
    }

    private static String stripCodeFence(String text) {
        String s = text.trim();
        if (s.startsWith("```")) {
            int firstNewline = s.indexOf('\n');
            if (firstNewline > 0) s = s.substring(firstNewline + 1);
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3);
        }
        return s.trim();
    }

    private static String cleanValue(String s) {
        if (s == null) return null;
        String trimmed = s.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > 255 ? trimmed.substring(0, 255) : trimmed;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    public record LocalizedNames(String hi, String mr, String kn) {}
}
