package com.gaodynasty.lordera.creation.mcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

public final class McpConfig {
    static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Logger LOG = LogUtils.getLogger();
    private static final Pattern ENV = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*)}");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\s+[^\\s\"',}]+");
    private static final Pattern CREDENTIAL = Pattern.compile(
            "(?i)(\\b(?:api[-_]?key|access[-_]?token|serverToken|bearerToken|token|password|secret|x-goog-api-key)\\b[\"']?\\s*[:=]\\s*[\"']?)[^\\s\"',}&]+");

    private static final class Holder {
        static final McpConfig INSTANCE = load(FMLPaths.CONFIGDIR.get().resolve("lordera_creation_mcp.json"));
    }
    public static McpConfig get() { return Holder.INSTANCE; }

    private transient Path file;
    volatile boolean serverEnabled;
    volatile int serverPort = 27182;
    volatile String serverToken = "";
    volatile boolean allowRunCommand;
    private volatile List<Client> clients = List.of();

    public static final class Client {
        String name = "";
        String url = "";
        String bearerToken = "";
        boolean enabled;
        int timeoutSeconds = 30;

        String token() {
            String value = bearerToken == null ? "" : bearerToken.strip();
            var ref = ENV.matcher(value);
            if (!ref.matches()) return value;
            String key = System.getenv(ref.group(1));
            return key == null ? "" : key.strip();
        }
    }

    private McpConfig() {}
    public Path path() { return file; }
    public List<Client> clients() { return clients; }

    static McpConfig load(Path path) {
        McpConfig c = new McpConfig();
        c.file = path.toAbsolutePath().normalize();
        try {
            if (Files.exists(path)) {
                McpConfig parsed = read(path);
                parsed.file = c.file;
                c = parsed;
            }
        } catch (Exception ignored) {
            LOG.warn("MCP configuration unreadable. Local endpoint disabled.");
            c.serverToken = generate();
            return c;
        }
        int port = Math.clamp(c.serverPort, 1024, 65535);
        boolean newToken = c.serverToken == null || !c.serverToken.matches("[0-9a-fA-F]{64}");
        if (newToken) c.serverToken = generate();
        if (newToken || port != c.serverPort) {
            c.serverPort = port;
            c.save();
        }
        return c;
    }

    private static McpConfig read(Path path) throws java.io.IOException {
        var parsed = PRETTY.fromJson(Files.readString(path, StandardCharsets.UTF_8), McpConfig.class);
        parsed.clients = parsed.clients == null ? List.of() : List.copyOf(parsed.clients);
        return parsed;
    }

    // The client list is edited in the local JSON. Keep unsaved-in-game edits on server toggles.
    synchronized void reloadClients() throws java.io.IOException {
        if (Files.exists(file)) clients = read(file).clients;
    }

    private static String generate() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    void regenerate() { serverToken = generate(); save(); }

    synchronized void save() {
        Path tmp = null;
        try {
            reloadClients();
            Files.createDirectories(file.getParent());
            tmp = Files.createTempFile(file.getParent(), "lordera_creation_mcp-", ".tmp");
            Files.writeString(tmp, PRETTY.toJson(this), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception ignored) {
            LOG.warn("Cannot save MCP configuration. Check the JSON and file permissions.");
        } finally {
            if (tmp != null) try { Files.deleteIfExists(tmp); } catch (Exception ignored) {}
        }
    }

    String clipboardJson() {
        var headers = new JsonObject();
        headers.addProperty("Authorization", "Bearer " + serverToken);
        var endpoint = new JsonObject();
        endpoint.addProperty("type", "http");
        endpoint.addProperty("url", "http://127.0.0.1:" + serverPort + "/mcp");
        endpoint.add("headers", headers);
        var servers = new JsonObject();
        servers.add("lordera-creation", endpoint);
        var root = new JsonObject();
        root.add("mcpServers", servers);
        return PRETTY.toJson(root);
    }

    String hideTokens(String text) {
        if (!serverToken.isEmpty()) text = text.replace(serverToken, "***");
        for (Client client : clients) {
            String token = client.token();
            if (!token.isEmpty()) text = text.replace(token, "***");
        }
        return text;
    }

    String redact(String text) {
        return CREDENTIAL.matcher(BEARER.matcher(hideTokens(text)).replaceAll("Bearer ***")).replaceAll("$1***");
    }
}
