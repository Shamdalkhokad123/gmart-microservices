package com.gmart.llm;

import java.util.List;

/** Provider-agnostic LLM interface (Gemini implementation + easy swap for future providers). */
public interface LlmClient {

    record ChatTurn(String sender, String content) {
    }

    boolean isConfigured();

    String providerName();

    String generate(String systemPrompt, List<ChatTurn> history, String userPrompt);
}
