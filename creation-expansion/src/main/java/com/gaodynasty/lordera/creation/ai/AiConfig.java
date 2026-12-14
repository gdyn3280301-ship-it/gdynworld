package com.gaodynasty.lordera.creation.ai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/** Client-local settings. Only the literal reference is persisted for environment-backed keys. */
public final class AiConfig {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Pattern ENV = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");

    private static final class Holder {
        static final AiConfig INSTANCE = load(FMLPaths.CONFIGDIR.get().resolve("lordera_creation_ai.json"));
    }

    public static AiConfig get() { return Holder.INSTANCE; }

    private transient Path path;
    AiProvider provider = AiProvider.OPENAI_COMPATIBLE;
    String baseUrl = "";
    String model = "";
    String apiKey = "";
    int timeoutSeconds = 60;
    double temperature = 0.3;
    int maxTokens = 4096;
    static final int MAX_AGENT_STEPS = 128;
    int maxAgentSteps = 32;
    int maxFixRetries = 2;
    boolean previewBeforeApply = true;
    boolean includeApiContext = true;
    boolean localAgent;

    private AiConfig() {}

    static AiConfig load(Path file) {
        AiConfig config = new AiConfig();
        try {
            if (Files.exists(file)) {
                var saved = JSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), AiConfig.class);
                if (saved == null) throw new IllegalArgumentException();
                config = saved;
            }
        } catch (Exception ignored) {
            // Parser errors can contain fragments of the credential.
            LOG.warn("Cannot read AI settings. Using defaults.");
        }
        config.path = file.toAbsolutePath().normalize();
        config.normalize();
        return config;
    }

    public Path path() { return path; }

    private static String limit(String value, int length) {
        if (value == null) return "";
        return value.substring(0, Math.min(value.length(), length));
    }

    private void normalize() {
        if (provider == null) provider = AiProvider.OPENAI_COMPATIBLE;
        baseUrl = limit(baseUrl, 256);
        model = limit(model, 128);
        apiKey = limit(apiKey, 256);
        timeoutSeconds = Math.clamp(timeoutSeconds, 10, 180);
        temperature = Double.isFinite(temperature) ? Math.clamp(temperature, 0.0, 1.5) : 0.3;
        maxTokens = Math.clamp(maxTokens, 512, 16384);
        maxAgentSteps = Math.clamp(maxAgentSteps, 1, MAX_AGENT_STEPS);
        maxFixRetries = Math.clamp(maxFixRetries, 0, 5);
    }

    void save() {
        normalize();
        Path tmp = null;
        try {
            Files.createDirectories(path.getParent());
            tmp = Files.createTempFile(path.getParent(), "lordera_creation_ai-", ".tmp");
            Files.writeString(tmp, JSON.toJson(this), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, path, ATOMIC_MOVE, REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, path, REPLACE_EXISTING);
            }
        } catch (Exception ignored) {
            LOG.warn("Cannot save AI settings. Changes remain in memory.");
        } finally {
            if (tmp != null) {
                try { Files.deleteIfExists(tmp); }
                catch (Exception ignored) { LOG.warn("Cannot remove temporary AI settings file."); }
            }
        }
    }

    public String resolvedApiKey() {
        String key = apiKey.strip();
        if (!key.startsWith("${")) return key;
        var ref = ENV.matcher(key);
        if (!ref.matches()) return "";
        try {
            String value = System.getenv(ref.group(1));
            return value == null ? "" : value.strip();
        } catch (SecurityException ignored) {
            return "";
        }
    }

    public String maskedKey() { return resolvedApiKey().isEmpty() ? "" : "********"; }

    public String resolvedModel() { return model.isBlank() ? provider.defaultModel() : model.strip(); }

    /** Empty means invalid. Never fall back to another host when a custom URL is malformed. */
    public String resolvedBaseUrl() {
        String value = baseUrl.isBlank() ? provider.defaultBaseUrl() : baseUrl.strip();
        try {
            URI uri = URI.create(value);
            if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || uri.getPort() > 65535 || uri.getPort() == 0) return "";
            return value.replaceFirst("/+$", "");
        } catch (IllegalArgumentException ignored) {
            return "";
        }
    }
}
