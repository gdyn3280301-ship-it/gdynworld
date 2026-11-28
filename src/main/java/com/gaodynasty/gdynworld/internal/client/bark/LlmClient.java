package com.gaodynasty.gdynworld.internal.client.bark;

import com.gaodynasty.gdynworld.internal.config.GdynClientConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Minimal async LLM client: OpenAI-style chat completions (OpenAI, DeepSeek, Qwen, Ollama, LM Studio...)
 * or the Anthropic messages API. Off the game thread, short timeout; callers fall back to built-in
 * lines on any error. The key is only ever sent to the configured endpoint.
 */
public final class LlmClient {
    private static final Duration TIMEOUT = Duration.ofSeconds(8);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private LlmClient() {}

    public static boolean configured() {
        return !GdynClientConfig.llmUrl().isBlank() && !GdynClientConfig.llmModel().isBlank();
    }

    /** One completion: returns the model's text. */
    public static CompletableFuture<String> complete(String system, String user, int maxTokens) {
        try {
            HttpRequest request = GdynClientConfig.llmApi() == GdynClientConfig.LlmApi.ANTHROPIC
                    ? anthropic(system, user, maxTokens) : openai(system, user, maxTokens);
            boolean anthropic = GdynClientConfig.llmApi() == GdynClientConfig.LlmApi.ANTHROPIC;
            return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
                if (response.statusCode() / 100 != 2) {
                    throw new IllegalStateException("HTTP " + response.statusCode() + ": " + shorten(response.body()));
                }
                JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                return anthropic
                        ? json.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString()
                        : json.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
            });
        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private static HttpRequest openai(String system, String user, int maxTokens) {
        JsonObject body = new JsonObject();
        body.addProperty("model", GdynClientConfig.llmModel());
        body.addProperty("max_tokens", maxTokens);
        body.addProperty("temperature", 0.9);
        JsonArray messages = new JsonArray();
        messages.add(message("system", system));
        messages.add(message("user", user));
        body.add("messages", messages);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(trimSlash(GdynClientConfig.llmUrl()) + "/chat/completions"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (!GdynClientConfig.llmKey().isBlank()) {
            b.header("Authorization", "Bearer " + GdynClientConfig.llmKey());
        }
        return b.build();
    }

    private static HttpRequest anthropic(String system, String user, int maxTokens) {
        JsonObject body = new JsonObject();
        body.addProperty("model", GdynClientConfig.llmModel());
        body.addProperty("max_tokens", maxTokens);
        body.addProperty("system", system);
        JsonArray messages = new JsonArray();
        messages.add(message("user", user));
        body.add("messages", messages);
        String base = trimSlash(GdynClientConfig.llmUrl());
        String url = base.endsWith("/v1") ? base + "/messages" : base + "/v1/messages";
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("x-api-key", GdynClientConfig.llmKey())
                .header("anthropic-version", "2023-06-01")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
    }

    private static JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    static String shorten(String s) {
        s = s.replaceAll("\\s+", " ");
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }
}
