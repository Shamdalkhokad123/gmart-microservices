package com.gmart.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.config.CacheConfig;
import com.gmart.entity.Product;
import com.gmart.repository.ProductRepository;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ProductTranslationServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Executor directExecutor = Runnable::run;

    @Test
    void doesNothingWhenApiKeyIsBlank() {
        ProductRepository repo = mock(ProductRepository.class);
        CacheManager cacheManager = mock(CacheManager.class);
        ProductTranslationService service = new ProductTranslationService(
                "", "gemini-2.0-flash", "http://127.0.0.1:1", 5, objectMapper, repo, cacheManager, directExecutor);

        assertThat(service.isConfigured()).isFalse();
        service.scheduleAfterCommit(1, "Organic Honey", false);
        assertThat(service.translate("Organic Honey")).isEmpty();
        verifyNoInteractions(repo, cacheManager);
    }

    @Test
    void translatesViaGeminiSavesAndEvictsCaches() throws Exception {
        String geminiPayload = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "```json\\n{\\"hi\\":\\"जैविक शहद\\",\\"mr\\":\\"सेंद्रिय मध\\",\\"kn\\":\\"ಸಾವಯವ ಜೇನುತುಪ್ಪ\\"}\\n```"
                      }]
                    }
                  }]
                }
                """;

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/models/gemini-2.0-flash:generateContent", exchange -> {
            byte[] bytes = geminiPayload.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();

        try {
            int port = server.getAddress().getPort();
            Product p = new Product(7, "Organic Honey", "Pure honey", "Pantry", new BigDecimal("250.00"), null);
            ProductRepository repo = mock(ProductRepository.class);
            when(repo.findById(7)).thenReturn(Optional.of(p));

            Cache byId = mock(Cache.class);
            Cache list = mock(Cache.class);
            Cache byCat = mock(Cache.class);
            CacheManager cacheManager = mock(CacheManager.class);
            when(cacheManager.getCache(CacheConfig.PRODUCT_BY_ID)).thenReturn(byId);
            when(cacheManager.getCache(CacheConfig.PRODUCTS)).thenReturn(list);
            when(cacheManager.getCache(CacheConfig.PRODUCTS_BY_CATEGORY)).thenReturn(byCat);

            ProductTranslationService service = new ProductTranslationService(
                    "test-key", "gemini-2.0-flash",
                    "http://127.0.0.1:" + port + "/v1beta", 5,
                    objectMapper, repo, cacheManager, directExecutor);

            service.scheduleAfterCommit(7, "Organic Honey", false);

            assertThat(p.getNameHi()).isEqualTo("जैविक शहद");
            assertThat(p.getNameMr()).isEqualTo("सेंद्रिय मध");
            assertThat(p.getNameKn()).isEqualTo("ಸಾವಯವ ಜೇನುತುಪ್ಪ");
            verify(repo).save(p);
            verify(byId).evict(7);
            verify(list).clear();
            verify(byCat).clear();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void ignoresStaleTranslationIfProductWasRenamed() {
        Product p = new Product(9, "Green Apple", "", "Fruits", new BigDecimal("120.00"), null);
        ProductRepository repo = mock(ProductRepository.class);
        when(repo.findById(9)).thenReturn(Optional.of(p));

        ProductTranslationService service = new ProductTranslationService(
                "test-key", "gemini-2.0-flash", "http://127.0.0.1:1", 5,
                objectMapper, repo, mock(CacheManager.class), directExecutor);

        service.applyTranslation(9, "Red Apple",
                new ProductTranslationService.LocalizedNames("लाल सेब", "लाल सफरचंद", "ಕೆಂಪು ಸೇಬು"), true);

        assertThat(p.getNameHi()).isNull();
        verify(repo, never()).save(any());
    }

    @Test
    void respectsOverwriteFlagForExistingNames() {
        Product p = new Product(10, "Fresh Milk", "", "Dairy", new BigDecimal("60.00"), null);
        p.setNameHi("पुराना नाम");
        ProductRepository repo = mock(ProductRepository.class);
        when(repo.findById(10)).thenReturn(Optional.of(p));

        ProductTranslationService service = new ProductTranslationService(
                "test-key", "gemini-2.0-flash", "http://127.0.0.1:1", 5,
                objectMapper, repo, mock(CacheManager.class), directExecutor);

        var translated = new ProductTranslationService.LocalizedNames("ताज़ा दूध", "ताजे दूध", "ತಾಜಾ ಹಾಲು");

        // When overwriteExisting=false, keep existing Hindi value and fill missing mr/kn
        service.applyTranslation(10, "Fresh Milk", translated, false);
        assertThat(p.getNameHi()).isEqualTo("पुराना नाम");
        assertThat(p.getNameMr()).isEqualTo("ताजे दूध");
        assertThat(p.getNameKn()).isEqualTo("ತಾಜಾ ಹಾಲು");

        // When overwriteExisting=true (renamed product), overwrite Hindi too
        service.applyTranslation(10, "Fresh Milk", translated, true);
        assertThat(p.getNameHi()).isEqualTo("ताज़ा दूध");
    }

    /** A task per product would overflow the executor's queue and fail the whole upload. */
    @Test
    void manyNewProductsAreTranslatedInOneBackgroundTask() {
        java.util.List<Runnable> tasks = new java.util.ArrayList<>();
        ProductTranslationService service = new ProductTranslationService(
                "test-key", "gemini-2.0-flash", "http://127.0.0.1:1", 5,
                objectMapper, mock(ProductRepository.class), mock(CacheManager.class), tasks::add);
        service.scheduleAllAfterCommit(java.util.stream.IntStream.range(0, 1000)
                .mapToObj(i -> new Product(i, "P" + i, "", "Fruits", BigDecimal.ONE, null)).toList());
        assertThat(tasks).hasSize(1);
    }
}
