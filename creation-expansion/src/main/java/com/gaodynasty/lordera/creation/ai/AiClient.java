package com.gaodynasty.lordera.creation.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public final class AiClient {
    private AiClient() {}

    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static final Executor IO = task -> Thread.startVirtualThread(task);
    private static final class Transport {
        static final HttpClient HTTP = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(20))
                .build();
    }

    public enum Failure { INVALID_URL, MISSING_KEY, INVALID_KEY, INVALID_MODEL, TIMEOUT, HTTP, NETWORK, UNEXPECTED }
    public record TestResult(AiProvider provider, String model, long elapsedMillis, int status, Failure failure) {
        public boolean success() { return failure == null; }
    }

    public record AiRequest(String system, String prompt) {}
    public record AiResponse(String text) {}
    public record ChatMessage(String role, String content,List<String> suggestions) {
        public ChatMessage(String role,String content) { this(role,content,List.of()); }
        public ChatMessage {
            suggestions=suggestions==null?List.of():suggestions.stream().filter(s->s!=null && !s.isBlank() && s.length()<=120).limit(3).toList();
            if (role == null || !Set.of("system","user","assistant").contains(role) || content == null)
                throw new IllegalArgumentException("Invalid chat message");
        }
    }
    public record ChatRequest(List<ChatMessage> messages) {
        public ChatRequest { messages = List.copyOf(messages); }
    }
    public record ChatResult(AiProvider provider, String model, String reply, long elapsedMillis, int status, Failure failure) {
        public boolean success() { return failure == null; }
    }

    public static CompletableFuture<AiResponse> complete(AiRequest request) {
        var messages = new ArrayList<ChatMessage>();
        if (request.system() != null && !request.system().isBlank())
            messages.add(new ChatMessage("system",request.system()));
        messages.add(new ChatMessage("user", request.prompt()));
        return chat(AiConfig.get(), new ChatRequest(messages)).thenApply(result -> {
            if (!result.success()) throw new IllegalStateException(result.failure().name() + " " + result.status());
            return new AiResponse(result.reply());
        });
    }

    public static CompletableFuture<TestResult> testConnection(AiConfig config) {
        var ping = new ChatRequest(List.of(new ChatMessage("user","ping")));
        return send(config,ping,true).thenApply(r -> new TestResult(r.provider(),r.model(),r.elapsedMillis(),r.status(),r.failure()));
    }

    public static CompletableFuture<ChatResult> chat(AiConfig config, ChatRequest request) {
        return send(config,request,false);
    }

    static String redact(String text,String key) {
        return key.isEmpty() ? text : text.replace(key,"***");
    }

    private static CompletableFuture<ChatResult> send(AiConfig config, ChatRequest chat, boolean probe) {
        // Capture a single configuration snapshot before dispatching. Never log requests or provider bodies.
        AiProvider provider = config.provider;
        String url = config.resolvedBaseUrl();
        String model = config.resolvedModel();
        String key = config.resolvedApiKey();
        int timeout = probe ? Math.min(config.timeoutSeconds,20) : config.timeoutSeconds;
        int tokens = probe ? 16 : config.maxTokens;
        double temperature = config.temperature;
        Failure invalid = null;
        if (url.isEmpty()) invalid = Failure.INVALID_URL;
        else if (key.isEmpty() && provider.requiresApiKey()) invalid = Failure.MISSING_KEY;
        else if (key.chars().anyMatch(c -> c < 33 || c > 126)) invalid = Failure.INVALID_KEY;
        else if (model.chars().anyMatch(Character::isISOControl)
                || (!key.isEmpty() && model.contains(key))
                || (provider == AiProvider.GEMINI && !model.matches("[A-Za-z0-9_.-]+"))) invalid = Failure.INVALID_MODEL;
        else if (chat.messages().isEmpty()) invalid = Failure.UNEXPECTED;
        if (invalid != null) return CompletableFuture.completedFuture(new ChatResult(provider,"","",0,0,invalid));

        long start = System.nanoTime();
        var response = CompletableFuture.supplyAsync(() -> {
            var request = request(provider,url,model,key,timeout,tokens,temperature,chat,probe);
            return Transport.HTTP.sendAsync(request,HttpResponse.BodyHandlers.ofInputStream());
        },IO).thenCompose(f -> f);
        var result = response.thenApplyAsync(r -> {
            int status = r.statusCode();
            String reply = "";
            Failure failure = null;
            try (InputStream stream = r.body()) {
                if (status < 200 || status >= 300) failure = Failure.HTTP;
                else if (r.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT).startsWith("text/html"))
                    failure = Failure.UNEXPECTED;
                else if (!probe) {
                    byte[] bytes = stream.readNBytes(MAX_RESPONSE_BYTES+1);
                    if (bytes.length > MAX_RESPONSE_BYTES) failure = Failure.UNEXPECTED;
                    else {
                        var json = JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
                        reply = redact(parse(provider,json).strip(),key);
                        if (reply.isBlank()) failure = Failure.UNEXPECTED;
                    }
                }
            } catch (IOException ignored) {
                failure = Failure.NETWORK;
            } catch (RuntimeException | StackOverflowError ignored) {
                failure = Failure.UNEXPECTED;
            }
            return new ChatResult(provider,model,failure == null ? reply : "",elapsed(start),status,failure);
        },IO);
        return result.orTimeout(timeout,TimeUnit.SECONDS).exceptionally(error -> {
            Throwable cause = error instanceof CompletionException ? error.getCause() : error;
            boolean expired = cause instanceof HttpTimeoutException || cause instanceof TimeoutException;
            // A response body may still be streaming after the HTTP headers have arrived.
            if (expired) response.thenAcceptAsync(r -> {
                try { r.body().close(); } catch (IOException ignored) {}
            },IO);
            return new ChatResult(provider,"","",elapsed(start),0,expired ? Failure.TIMEOUT : Failure.NETWORK);
        });
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
    }

    private static HttpRequest request(AiProvider provider,String base,String model,String key,int timeout,
                                       int tokens,double temperature,ChatRequest chat,boolean probe) {
        var builder = HttpRequest.newBuilder().timeout(Duration.ofSeconds(timeout))
                .header("Content-Type","application/json").header("Accept","application/json");
        var body = new JsonObject();
        var messages = new JsonArray();
        var system = new StringJoiner("\n\n");
        boolean gemini = provider == AiProvider.GEMINI;
        boolean claude = provider == AiProvider.ANTHROPIC;
        for (ChatMessage message : chat.messages()) {
            if ((gemini || claude) && message.role().equals("system")) {
                system.add(message.content());
                continue;
            }
            if (gemini) {
                var entry = parts(message.content());
                entry.addProperty("role",message.role().equals("assistant") ? "model" : "user");
                messages.add(entry);
            } else {
                var entry = new JsonObject();
                entry.addProperty("role",message.role());
                entry.addProperty("content",message.content());
                messages.add(entry);
            }
        }
        if (gemini) {
            builder.uri(URI.create(base + "/v1beta/models/" + model + ":generateContent")).header("x-goog-api-key",key);
            if (system.length()>0) body.add("systemInstruction",parts(system.toString()));
            body.add("contents",messages);
            var generation = new JsonObject();
            generation.addProperty("maxOutputTokens",tokens);
            if (!probe) generation.addProperty("temperature",temperature);
            body.add("generationConfig",generation);
        } else {
            body.addProperty("model",model);
            body.add("messages",messages);
            boolean gpt5 = provider == AiProvider.OPENAI_COMPATIBLE && model.startsWith("gpt-5");
            body.addProperty(gpt5 ? "max_completion_tokens" : "max_tokens",tokens);
            if (claude) {
                builder.uri(URI.create(base + "/v1/messages")).header("x-api-key",key)
                        .header("anthropic-version","2023-06-01");
                if (system.length()>0) body.addProperty("system",system.toString());
                if (!probe) body.addProperty("temperature",Math.min(1.0,temperature));
            } else {
                builder.uri(URI.create(base + "/chat/completions"));
                if (!key.isEmpty()) builder.header("Authorization","Bearer " + key);
                // Reasoning endpoints may reject non-default sampling parameters.
                if (!probe && !gpt5 && !model.equals("deepseek-reasoner")) body.addProperty("temperature",temperature);
            }
        }
        return builder.POST(HttpRequest.BodyPublishers.ofString(body.toString(),StandardCharsets.UTF_8)).build();
    }

    private static JsonObject parts(String content) {
        var part = new JsonObject();
        part.addProperty("text",content);
        var parts = new JsonArray();
        parts.add(part);
        var entry = new JsonObject();
        entry.add("parts",parts);
        return entry;
    }

    private static String parse(AiProvider provider, JsonObject json) {
        if (provider == AiProvider.OPENAI_COMPATIBLE || provider == AiProvider.OLLAMA) {
            var message = json.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message");
            return text(message.get("content"));
        }
        boolean claude = provider == AiProvider.ANTHROPIC;
        var parts = claude ? json.getAsJsonArray("content") : json.getAsJsonArray("candidates")
                .get(0).getAsJsonObject().getAsJsonObject("content").getAsJsonArray("parts");
        var reply = new StringBuilder();
        for (var value : parts) {
            var part = value.getAsJsonObject();
            if (claude && !"text".equals(text(part.get("type")))) continue;
            if (!claude && part.has("thought") && part.get("thought").getAsBoolean()) continue;
            if (part.has("text")) reply.append(text(part.get("text")));
        }
        return reply.toString();
    }

    private static String text(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException();
        return value.getAsString();
    }
}
