package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.logging.LogUtils;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * OP 在游戏里管理服务端的外置脚本：列出、下载、上传（新建或覆盖）、删除。每个请求都在服务端重新查 OP 权限（{@code hasPermissions(2)}）。
 * 按脚本 ID（{@code server:路径}，不带 .java）定位到服务端脚本目录，路径只能在这个目录里。
 * 上传：先写进去、编译校验、重载；有错就还原成旧版再重载，把行号和诊断发回去（旧版一直在跑）。删除走同一套重载卸载（挂载、技能、回调都撤掉）。
 */
public final class ScriptFileNet {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 单个脚本文件的上限（字节）。 */
    public static final int MAX_FILE = 256 * 1024;

    public enum Action { LIST, DOWNLOAD, UPLOAD, DELETE }

    private ScriptFileNet() {}

    /** 客户端 → 服务端：一个操作。上传时带内容。 */
    public record Request(Action action, String id, String text) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_file"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> Action.values()[i], Action::ordinal), Request::action,
                ByteBufCodecs.stringUtf8(256), Request::id,
                ByteBufCodecs.stringUtf8(MAX_FILE), Request::text,
                Request::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 服务端 → 客户端：结果。列表放在 lines，下载放在 text，诊断放在 lines。 */
    public record Reply(Action action, String id, boolean ok, String text, List<String> lines) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "script_file_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(i -> Action.values()[i], Action::ordinal), Reply::action,
                ByteBufCodecs.stringUtf8(256), Reply::id,
                ByteBufCodecs.BOOL, Reply::ok,
                ByteBufCodecs.stringUtf8(MAX_FILE), Reply::text,
                ByteBufCodecs.stringUtf8(512).apply(ByteBufCodecs.list(512)), Reply::lines,
                Reply::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 脚本 ID → 服务端脚本目录里的文件；不在目录里（../ 之类）返回 null。 */
    @Nullable
    static Path fileOf(String id) {
        String path = id.startsWith(ScriptLibrary.SERVER + ":") ? id.substring(ScriptLibrary.SERVER.length() + 1) : id;
        if (path.isEmpty() || path.contains("..") || path.startsWith("/") || path.contains(":")) {
            return null;
        }
        Path root = ScriptFiles.root().toAbsolutePath().normalize();
        Path file = root.resolve(path + ".java").normalize();
        return file.startsWith(root) ? file : null;
    }

    public static void handle(Request req, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            return;
        }
        context.enqueueWork(() -> {
            if (!player.hasPermissions(2)) {
                reply(player, req, false, "", List.of("message.gdynworld.ops_only"));
                return;
            }
            try {
                switch (req.action()) {
                    case LIST -> list(player, req);
                    case DOWNLOAD -> download(player, req);
                    case UPLOAD -> upload(player, req);
                    case DELETE -> delete(player, req);
                }
            } catch (IOException e) {
                LOGGER.warn("Script file {} {} failed", req.action(), req.id(), e);
                reply(player, req, false, "", List.of(e.toString()));
            }
        });
    }

    private static void list(ServerPlayer player, Request req) throws IOException {
        Path root = ScriptFiles.root();
        List<String> ids = new ArrayList<>();
        if (Files.isDirectory(root)) {
            try (var walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    if (p.toString().endsWith(".java") && !ScriptFiles.isIgnored(root, p)) {
                        String rel = root.relativize(p).toString().replace('\\', '/');
                        ids.add(ScriptLibrary.SERVER + ":" + rel.substring(0, rel.length() - 5));
                    }
                }
            }
        }
        reply(player, req, true, "", ids.subList(0, Math.min(ids.size(), 512)));
    }

    private static void download(ServerPlayer player, Request req) throws IOException {
        Path file = fileOf(req.id());
        if (file == null || !Files.isRegularFile(file)) {
            reply(player, req, false, "", List.of("message.gdynworld.script_file.missing"));
            return;
        }
        reply(player, req, true, Files.readString(file, StandardCharsets.UTF_8), List.of());
    }

    private static void upload(ServerPlayer player, Request req) throws IOException {
        Path file = fileOf(req.id());
        if (file == null) {
            reply(player, req, false, "", List.of("message.gdynworld.script_file.bad_id"));
            return;
        }
        String old = Files.isRegularFile(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
        Files.createDirectories(file.getParent());
        Files.writeString(file, req.text(), StandardCharsets.UTF_8);
        ScriptRuntime.reload(player.server);
        List<String> problems = problemsOf(file);
        if (!problems.isEmpty()) {
            // 编译不过：还原旧版（没有旧版就删掉），旧版继续跑
            if (old != null) {
                Files.writeString(file, old, StandardCharsets.UTF_8);
            } else {
                Files.deleteIfExists(file);
            }
            ScriptRuntime.reload(player.server);
            reply(player, req, false, "", problems);
            return;
        }
        reply(player, req, true, "", List.of());
    }

    private static void delete(ServerPlayer player, Request req) throws IOException {
        Path file = fileOf(req.id());
        if (file == null || !Files.isRegularFile(file)) {
            reply(player, req, false, "", List.of("message.gdynworld.script_file.missing"));
            return;
        }
        Files.delete(file);
        ScriptRuntime.reload(player.server);   // 卸载：挂载、技能、回调随重载撤掉
        reply(player, req, true, "", List.of());
    }

    /** 这个文件这次重载的编译错误（带行号）。 */
    private static List<String> problemsOf(Path file) {
        String rel = ScriptFiles.root().toAbsolutePath().normalize().relativize(file).toString().replace('\\', '/');
        Path key = Path.of(ScriptLibrary.SERVER + "/" + rel);
        List<String> out = new ArrayList<>();
        ScriptRuntime.errors().forEach((p, msgs) -> {
            if (p.equals(key) || p.toString().replace('\\', '/').equals(ScriptLibrary.SERVER + "/" + rel)) {
                out.addAll(msgs);
            }
        });
        return out;
    }

    private static void reply(ServerPlayer player, Request req, boolean ok, String text, List<String> lines) {
        PacketDistributor.sendToPlayer(player, new Reply(req.action(), req.id(), ok, text, lines));
    }

    /** 客户端：结果交给客户端命令处理（写文件、聊天栏提示）。 */
    public static void onReply(Reply reply, IPayloadContext context) {
        context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.script.ScriptFileCommands.onReply(reply));
    }

    static Component msg(String key, Object... args) {
        return Component.translatable(key, args);
    }
}
