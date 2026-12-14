package com.gaodynasty.lordera.creation.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** One server-scoped instance, independent of the player's local AI configuration. */
public final class ServerAiConfig {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Pattern ENV = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");
    private static final Map<MinecraftServer, ServerAiConfig> INSTANCES = new WeakHashMap<>();

    boolean enabled;
    AiProvider provider = AiProvider.OPENAI_COMPATIBLE;
    String baseUrl = "";
    String model = "";
    String apiKey = "";
    int timeoutSeconds = 60;
    double temperature = 0.3;
    int maxTokens = 4096;
    int maxRequestsPerMinute = 20;
    int dailyRequests = 25;
    int dailyPlayerTokens = 100000;
    int dailyServerTokens = 1000000;
    private transient boolean unreadable;

    private ServerAiConfig() {}

    private static Path file(MinecraftServer server) {
        return server.getServerDirectory().resolve("config").resolve("lordera_creation_ai_server.json");
    }

    public static synchronized ServerAiConfig get(MinecraftServer server) {
        return INSTANCES.computeIfAbsent(server, s -> load(file(s)));
    }

    public static void save(MinecraftServer server) {
        get(server).write(file(server));
    }

    static ServerAiConfig load(Path path) {
        try {
            if (Files.notExists(path)) return new ServerAiConfig();
            var c = JSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), ServerAiConfig.class);
            if (c == null || c.provider == null) throw new IllegalArgumentException();
            c.baseUrl = c.baseUrl == null ? "" : c.baseUrl;
            c.model = c.model == null ? "" : c.model;
            c.apiKey = c.apiKey == null ? "" : c.apiKey;
            if (c.baseUrl.length() > 256 || c.model.length() > 128 || c.apiKey.length() > 256)
                throw new IllegalArgumentException();
            c.timeoutSeconds = Math.clamp(c.timeoutSeconds,10,180);
            c.temperature = Double.isFinite(c.temperature) ? Math.clamp(c.temperature,0,1.5) : 0.3;
            c.maxTokens = Math.clamp(c.maxTokens,512,16384);
            c.maxRequestsPerMinute = Math.clamp(c.maxRequestsPerMinute,1,120);
            c.dailyRequests=Math.clamp(c.dailyRequests,1,10000);
            c.dailyPlayerTokens=Math.clamp(c.dailyPlayerTokens,1000,100000000);
            c.dailyServerTokens=Math.clamp(c.dailyServerTokens,1000,1000000000);
            c.resolvedBaseUrl();
            return c;
        } catch (IOException | RuntimeException ignored) {
            // A parser exception can quote credentials. Preserve the original file for recovery.
            LogUtils.getLogger().warn("Cannot read server AI settings. Shared AI disabled until configuration is repaired.");
            var fallback = new ServerAiConfig();
            fallback.unreadable = true;
            return fallback;
        }
    }

    void write(Path path) {
        if (unreadable) throw new IllegalStateException("Cannot overwrite unreadable server AI settings");
        resolvedBaseUrl();
        try {
            Files.createDirectories(path.getParent());
            Path tmp = Files.createTempFile(path.getParent(),"lordera_creation_ai_server-", ".tmp");
            try {
                Files.writeString(tmp,JSON.toJson(this),StandardCharsets.UTF_8);
                try {
                    Files.move(tmp,path,ATOMIC_MOVE,REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(tmp,path,REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException | RuntimeException ignored) {
            // Propagate a sanitized failure so the server settings transaction rolls back.
            throw new IllegalStateException("Cannot save server AI settings");
        }
    }

    public String resolvedApiKey() {
        String raw = apiKey.strip();
        if (!raw.startsWith("${")) return raw;
        var ref = ENV.matcher(raw);
        if (!ref.matches()) return "";
        try {
            String key = System.getenv(ref.group(1));
            return key == null ? "" : key.strip();
        } catch (SecurityException ignored) {
            return "";
        }
    }

    public String resolvedModel() { return model.isBlank() ? provider.defaultModel() : model.strip(); }

    public String resolvedBaseUrl() {
        String value = baseUrl.isBlank() ? provider.defaultBaseUrl() : baseUrl.strip();
        try {
            URI uri = URI.create(value);
            if (("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawQuery() == null
                    && uri.getRawFragment() == null && uri.getPort() != 0 && uri.getPort() <= 65535)
                return value.replaceFirst("/+$","");
        } catch (IllegalArgumentException ignored) {}
        throw new IllegalArgumentException("Invalid server AI base URL");
    }
}
