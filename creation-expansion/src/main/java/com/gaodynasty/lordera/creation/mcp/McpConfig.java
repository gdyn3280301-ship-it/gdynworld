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
    /** 0 表示启动时由系统自动动态分配空闲本机端口；1024-65535 表示固定端口。 */
    volatile int serverPort = 0;
    // Auto mode reuses the last successful port so copied client configurations survive a restart.
    int lastAutoPort;
    /** 当前已绑定并运行中的实际端口（不落盘）。 */
    transient volatile int activePort = 0;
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
        int port = c.serverPort <= 0 ? 0 : Math.clamp(c.serverPort, 1024, 65535);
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

    int effectivePort() {
        return activePort > 0 ? activePort : serverPort;
    }

    String clipboardJson() {
        var headers = new JsonObject();
        headers.addProperty("Authorization", "Bearer " + serverToken);
        var endpoint = new JsonObject();
        endpoint.addProperty("type", "http");
        endpoint.addProperty("url", "http://127.0.0.1:" + effectivePort() + "/mcp");
        endpoint.add("headers", headers);
        var servers = new JsonObject();
        servers.add("lordera-creation", endpoint);
        var root = new JsonObject();
        root.add("mcpServers", servers);
        return PRETTY.toJson(root);
    }

    String agentGuideText() {
        return """
                # 领主纪元（LordEra）本机 MCP 接入指南

                ## 1A. Claude Code / Cursor / Windsurf（JSON 配置）
                ```json
                %s
                ```

                ## 1B. Codex CLI（~/.codex/config.toml）
                ```toml
                [mcp_servers.lordera-creation]
                url = "http://127.0.0.1:%d/mcp"
                http_headers = { Authorization = "Bearer %s" }
                ```

                ## 2. 常用工具（已接入后可直接让 AI 调用）
                - `lordera_list_dir` / `lordera_read_file`：浏览和读取游戏版本目录下任意文件（含 `saves/` 单人存档、`gdynworld/`、`config/`、`mods/` 等，方便单人迁移）
                - `lordera_read_files`：paths 一次传 1–16 个相对路径，合计 512 KiB。目录翻页时使用 nextOffset 作为下一次 offset。
                - `lordera_list_packs`：快速列出脚本包。传 counts=true 才统计文件数
                - `lordera_list_scripts` / `lordera_read_script`：按 pack 和 root 浏览/读取脚本
                - `lordera_check_script`：写完脚本先用它查能不能加载，不落盘、不重载，返回行号
                - `lordera_profile`：采几秒，看最费时的方法、脚本和卡住的那几下
                - `lordera_import_files`：小批量推送文本脚本并热重载（返回编译报错与行号；联机单次上限 960 KiB）
                - `lordera_sync_push` / `lordera_sync_pull` / `lordera_sync_rollback`：【推荐】直接复用创造附属 OpSync 分片通道上传/下载/删除/回滚大包与 GLB
                - `lordera_sync_result`：若同步返回 done=false，请带 job 和 waitMs=1500 查询，直到 done=true 再看 ok。不要重复提交。
                - `lordera_check_errors` / `lordera_status`：查看当前加载脚本数、包列表和编译报错摘要
                - `lordera_recent_logs`：拉取最新日志排查运行错误
                - `lordera_list_slots` / `lordera_run_command`：查看已分配物品/方块槽位或在单人服执行测试指令

                ## 3. 分包推送规范
                - 脚本路径统一为 `<包ID>/<相对路径>`（或单独传 `pack` 字段），例如 `pack: "friends_myh", root: "server_scripts", path: "friends/myh/MyItem.java"`。
                - 贴图/模型引用命名空间请与包 ID 保持一致（如 `"friends_myh:models/..."`）。
                """.formatted(clipboardJson(), effectivePort(), serverToken);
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
