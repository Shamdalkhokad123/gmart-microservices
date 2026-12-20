package com.gmart.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.*;

/**
 * Google Gemini REST API client (generativelanguage.googleapis.com).
 * Configured via GEMINI_API_KEY and GEMINI_MODEL. Zero extra SDK dependencies.
 */
@Component
public class GeminiLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(GeminiLlmClient.class);

    private final String apiKey;
    private final String model;
    private final RestClient http;
    private final ObjectMapper objectMapper;

    public GeminiLlmClient(
            @Value("${gmart.assistant.gemini.api-key:}") String apiKey,
            @Value("${gmart.assistant.gemini.model:gemini-2.0-flash}") String model,
            @Value("${gmart.assistant.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}") String baseUrl,
            @Value("${gmart.assistant.gemini.timeout-seconds:20}") int timeoutSeconds,
            ObjectMapper objectMapper) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "gemini-2.0-flash" : model.trim();
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(Math.max(5, timeoutSeconds)));
        this.http = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    @Override
    public String providerName() {
        return "gemini:" + model;
    }

    public String getModel() {
        return model;
    }

    @Override
    public String generate(String systemPrompt, List<ChatTurn> history, String userPrompt) {
        if (!isConfigured()) {
            throw new IllegalStateException("Gemini API key is not configured");
        }

        List<Map<String, Object>> contents = new ArrayList<>();
        if (history != null) {
            for (ChatTurn turn : history) {
                String role = "USER".equalsIgnoreCase(turn.sender()) ? "user" : "model";
                contents.add(Map.of("role", role, "parts", List.of(Map.of("text", turn.content()))));
            }
        }
        contents.add(Map.of("role", "user", "parts", List.of(Map.of("text", userPrompt))));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("system_instruction", Map.of("parts", List.of(Map.of("text", systemPrompt))));
        body.put("contents", contents);
        body.put("generationConfig", Map.of("temperature", 0.2, "maxOutputTokens", 1200));

        JsonNode response = http.post()
                .uri("/models/{model}:generateContent?key={key}", model, apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response == null) {
            throw new RuntimeException("Empty response from Gemini");
        }
        JsonNode textNode = response.path("candidates").path(0).path("content").path("parts").path(0).path("text");
        if (textNode.isMissingNode() || textNode.asText().isBlank()) {
            log.warn("Unexpected Gemini payload: {}", objectMapper.valueToTree(response));
            throw new RuntimeException("Gemini returned no text candidate");
        }
        return textNode.asText().trim();
    }
}
