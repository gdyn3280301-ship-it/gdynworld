package com.gaodynasty.lordera.creation.ai;

import java.util.Locale;

public enum AiProvider {
    OPENAI_COMPATIBLE("https://api.openai.com/v1", "gpt-5-mini", true),
    ANTHROPIC("https://api.anthropic.com", "claude-haiku-4-5", true),
    GEMINI("https://generativelanguage.googleapis.com", "gemini-3.5-flash", true),
    OLLAMA("http://127.0.0.1:11434/v1", "llama3.2", false);

    private final String baseUrl;
    private final String model;
    private final boolean keyRequired;

    AiProvider(String baseUrl, String model, boolean keyRequired) {
        this.baseUrl = baseUrl;
        this.model = model;
        this.keyRequired = keyRequired;
    }

    public String defaultBaseUrl() { return baseUrl; }
    public String defaultModel() { return model; }
    public boolean requiresApiKey() { return keyRequired; }
    public String languageKey() { return "settings.lordera_creation.ai.provider." + name().toLowerCase(Locale.ROOT); }
}
