package com.gaodynasty.gdynworld.internal.asset;

import com.gaodynasty.gdynworld.api.script.Notices;
import com.gaodynasty.gdynworld.GdynWorld;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.google.gson.JsonParser;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * 外置资源的 OP 命令（下载好直接放进 {@code gdynworld/packs/local/assets/}，{@link AssetSync} 一秒内发现并分发给客户端）：
 * <ul>
 *   <li>{@code /lordera asset skin <名字> <正版玩家名>}：按原版查玩家档案的做法（和玩家头颅一样）取他的皮肤，存成 {@code skins/<名字>.png}；
 *       有披风的同时存 {@code capes/<名字>.png}。</li>
 *   <li>{@code /lordera asset url <skin|cape|model|model_texture|sound|particle> <名字> <网址>}：从网址下载（PNG、Bedrock {@code .geo.json} 或 OGG）。</li>
 *   <li>{@code /lordera asset list}、{@code /lordera asset delete <路径>}。</li>
 *   <li>{@code /lordera look <NPC> skin|cape|model <ID>}、{@code /lordera look <NPC> chain <节数>}（试多体节）、{@code /lordera look <NPC> reset}：直接给 NPC 换上（测试用，脚本里用 {@code NpcLook}）。</li>
 * </ul>
 * 下载在后台线程，文件大小沿用 {@link AssetSync#limit}，PNG 查文件头与尺寸，模型查是不是几何体 JSON。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class AssetCommands {
    private static final Pattern NAME = Pattern.compile("[a-z0-9_\\-]+(/[a-z0-9_\\-]+)*");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .executor(com.gaodynasty.gdynworld.internal.concurrent.Workers.background())
            .build();

    private enum Kind {
        SKIN("skins/", ".png"), CAPE("capes/", ".png"), MODEL("models/", ".geo.json"), MODEL_TEXTURE("models/", ".png"),
        SOUND("sounds/", ".ogg"), PARTICLE("particles/", ".png");

        final String dir, ext;

        Kind(String dir, String ext) {
            this.dir = dir;
            this.ext = ext;
        }

        String id(String name) {
            return com.gaodynasty.gdynworld.internal.pack.Packs.LOCAL + ":" + dir + name;
        }
    }

    private AssetCommands() {}

    @SubscribeEvent
    static void onRegister(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("asset").requires(s -> s.hasPermission(2))
                .then(Commands.literal("list").executes(AssetCommands::list))
                .then(Commands.literal("skin")
                        .then(Commands.argument("name", StringArgumentType.string())
                                .then(Commands.argument("player", StringArgumentType.word())
                                        .executes(AssetCommands::fromPlayer))))
                .then(Commands.literal("url")
                        .then(Commands.argument("kind", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[] {"skin", "cape", "model", "model_texture", "sound", "particle"}, b))
                                .then(Commands.argument("name", StringArgumentType.string())
                                        .then(Commands.argument("url", StringArgumentType.greedyString())
                                                .executes(AssetCommands::fromUrl)))))
                .then(Commands.literal("delete")
                        .then(Commands.argument("path", StringArgumentType.greedyString())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(files(), b))
                                .executes(AssetCommands::delete)))));
        event.getDispatcher().register(Commands.literal("lordera").then(Commands.literal("look").requires(s -> s.hasPermission(2))
                .then(Commands.argument("targets", EntityArgument.entities())
                        .then(Commands.literal("reset").executes(c -> look(c, "reset", "")))
                        .then(Commands.argument("what", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[] {"skin", "cape", "model", "chain"}, b))
                                .then(Commands.argument("id", StringArgumentType.greedyString())
                                        .executes(c -> look(c, StringArgumentType.getString(c, "what"), StringArgumentType.getString(c, "id"))))))));
    }

    // ---- 命令 ----

    private static int list(CommandContext<CommandSourceStack> ctx) {
        var src = ctx.getSource();
        src.sendSystemMessage(Component.translatable("message.gdynworld.asset.folder", com.gaodynasty.gdynworld.internal.pack.Packs.writable(com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS).toString()));
        for (String f : files()) {
            long size = 0;
            try {
                size = Files.size(com.gaodynasty.gdynworld.internal.pack.Packs.writable(com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS).resolve(f));
            } catch (IOException ignored) {
            }
            src.sendSystemMessage(Component.translatable("message.gdynworld.asset.entry", f, (size + 1023) / 1024));
        }
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> ctx) {
        String rel = StringArgumentType.getString(ctx, "path");
        Path root = com.gaodynasty.gdynworld.internal.pack.Packs.writable(com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS).toAbsolutePath().normalize();
        Path p = root.resolve(rel).normalize();
        if (!p.startsWith(root) || !Files.isRegularFile(p)) {
            ctx.getSource().sendFailure(Component.translatable("message.gdynworld.asset.missing", rel));
            return 0;
        }
        try {
            Files.delete(p);
        } catch (IOException e) {
            ctx.getSource().sendFailure(Component.translatable("message.gdynworld.asset.failed", e.getMessage()));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.asset.deleted", rel), true);
        return 1;
    }

    private static int fromUrl(CommandContext<CommandSourceStack> ctx) {
        var src = ctx.getSource();
        Kind kind;
        try {
            kind = Kind.valueOf(StringArgumentType.getString(ctx, "kind").toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            src.sendFailure(Component.translatable("message.gdynworld.asset.bad_kind"));
            return 0;
        }
        String name = StringArgumentType.getString(ctx, "name");
        if (!NAME.matcher(name).matches()) {
            src.sendFailure(Component.translatable("message.gdynworld.asset.bad_name"));
            return 0;
        }
        URI uri;
        try {
            uri = URI.create(StringArgumentType.getString(ctx, "url").trim());
        } catch (IllegalArgumentException e) {
            uri = null;
        }
        if (uri == null || uri.getHost() == null || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            src.sendFailure(Component.translatable("message.gdynworld.asset.bad_url"));
            return 0;
        }
        tell(src, Notices.Level.BUSY, Component.translatable("message.gdynworld.asset.downloading", uri.toString()));
        MinecraftServer server = src.getServer();
        download(uri,kind).thenApply(bytes -> save(kind, name, bytes)).whenComplete((id, err) -> server.execute(() -> report(src, id, err)));
        return 1;
    }

    private static int fromPlayer(CommandContext<CommandSourceStack> ctx) {
        var src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        String player = StringArgumentType.getString(ctx, "player");
        if (!NAME.matcher(name).matches()) {
            src.sendFailure(Component.translatable("message.gdynworld.asset.bad_name"));
            return 0;
        }
        MinecraftServer server = src.getServer();
        tell(src, Notices.Level.BUSY, Component.translatable("message.gdynworld.asset.downloading", player));
        // 原版取玩家头颅皮肤的同一条路：按名字查档案（带缓存），再从档案里拆出皮肤、披风的地址
        SkullBlockEntity.fetchGameProfile(player).thenCompose(profile -> {
            if (profile.isEmpty()) {
                throw new Failure("message.gdynworld.asset.no_player", player);
            }
            var textures = server.getSessionService().getTextures(profile.get());
            MinecraftProfileTexture skin = textures.skin();
            if (skin == null) {
                throw new Failure("message.gdynworld.asset.no_skin", player);
            }
            CompletableFuture<String> cape = textures.cape() == null ? CompletableFuture.completedFuture(null)
                    : download(URI.create(textures.cape().getUrl()),Kind.CAPE).thenApply(b -> save(Kind.CAPE, name, b));
            return download(URI.create(skin.getUrl()),Kind.SKIN).thenApply(b -> save(Kind.SKIN, name, b))
                    .thenCombine(cape, (s, c) -> new String[] {s, c});
        }).whenComplete((ids, err) -> server.execute(() -> {
            if (err != null) {
                report(src, null, err);
                return;
            }
            report(src, ids[0], null);
            if (ids[1] != null) {
                report(src, ids[1], null);
            }
        }));
        return 1;
    }

    private static int look(CommandContext<CommandSourceStack> ctx, String what, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        int n = 0;
        for (var e : EntityArgument.getEntities(ctx, "targets")) {
            if (!(e instanceof GdynNpc npc)) {
                continue;
            }
            switch (what) {
                case "skin" -> com.gaodynasty.gdynworld.api.script.NpcLook.skin(npc, id);
                case "cape" -> com.gaodynasty.gdynworld.api.script.NpcLook.cape(npc, id);
                case "model" -> com.gaodynasty.gdynworld.api.script.NpcLook.model(npc, id);
                case "chain" -> {   // 试多体节：/lordera look <NPC> chain 12
                    int count;
                    try {
                        count = Integer.parseInt(id.trim());
                    } catch (NumberFormatException ex) {
                        ctx.getSource().sendFailure(Component.translatable("message.gdynworld.asset.bad_kind"));
                        return 0;
                    }
                    com.gaodynasty.gdynworld.api.script.NpcBody.set(npc, com.gaodynasty.gdynworld.api.script.NpcBody.chain(count, 0.9, 0.8F, 0.8F));
                }
                case "reset" -> {
                    com.gaodynasty.gdynworld.api.script.NpcLook.reset(npc);
                    com.gaodynasty.gdynworld.api.script.NpcBody.clear(npc);
                }
                default -> {
                    ctx.getSource().sendFailure(Component.translatable("message.gdynworld.asset.bad_kind"));
                    return 0;
                }
            }
            n++;
        }
        int count = n;
        ctx.getSource().sendSuccess(() -> Component.translatable("message.gdynworld.look.done", count), true);
        return n;
    }

    // ---- 下载和保存 ----

    /** 命令里能说清楚的失败（语言键 + 参数）。 */
    private static final class Failure extends RuntimeException {
        final String key;
        final Object[] args;

        Failure(String key, Object... args) {
            super(key, null, false, false);
            this.key = key;
            this.args = args;
        }
    }

    private static CompletableFuture<byte[]> download(URI uri,Kind kind) {
        int limit=AssetSync.limit(kind.ext);
        HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).header("User-Agent", "LordEra").GET().build();
        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofInputStream()).thenApply(resp -> {
            try (InputStream in = resp.body()) {
                if (resp.statusCode() / 100 != 2) {
                    throw new Failure("message.gdynworld.asset.http", resp.statusCode());
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r;
                while ((r = in.read(buf)) > 0) {
                    if (out.size()+r > limit) {
                        throw new Failure("message.gdynworld.asset.too_big", limit / 1024);
                    }
                    out.write(buf, 0, r);
                }
                return out.toByteArray();
            } catch (IOException e) {
                throw new Failure("message.gdynworld.asset.failed", e.getMessage());
            }
        });
    }

    /** 查内容、写进外置资源目录（先写临时文件再改名，监视那边不会读到一半），返回资源 ID。 */
    private static String save(Kind kind, String name, byte[] data) {
        int limit = AssetSync.limit(kind.ext);
        if (data.length > limit) {
            throw new Failure("message.gdynworld.asset.too_big", limit / 1024);
        }
        if (kind.ext.equals(".ogg")) {
            if (data.length < 4 || data[0] != 'O' || data[1] != 'g' || data[2] != 'g' || data[3] != 'S') {
                throw new Failure("message.gdynworld.asset.not_ogg");
            }
        } else if (kind.ext.equals(".png")) {
            if (!AssetSync.validPng(data)) {
                throw new Failure("message.gdynworld.asset.not_png");
            }
        } else {
            try {
                if (!JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject().has("minecraft:geometry")) {
                    throw new Failure("message.gdynworld.asset.not_geo");
                }
            } catch (RuntimeException e) {
                throw e instanceof Failure f ? f : new Failure("message.gdynworld.asset.not_geo");
            }
        }
        Path file = com.gaodynasty.gdynworld.internal.pack.Packs.writable(com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS).resolve(kind.dir + name + kind.ext);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".part");
            Files.write(tmp, data);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new Failure("message.gdynworld.asset.failed", e.getMessage());
        }
        return kind == Kind.MODEL_TEXTURE ? Kind.MODEL.id(name) : kind.id(name);
    }

    /** 玩家看右上角小窗，控制台照旧。 */
    private static void tell(CommandSourceStack src, Notices.Level level, Component text) {
        if (src.getPlayer() != null) Notices.send(src.getPlayer(), Notices.ASSETS, level, text);
        else if (level == Notices.Level.BAD) src.sendFailure(text);
        else src.sendSystemMessage(text);
    }

    private static void report(CommandSourceStack src, String id, Throwable err) {
        if (err == null) {
            tell(src, Notices.Level.GOOD, Component.translatable("message.gdynworld.asset.saved", id));
            return;
        }
        Throwable t = err;
        while (t instanceof java.util.concurrent.CompletionException && t.getCause() != null) {
            t = t.getCause();
        }
        tell(src, Notices.Level.BAD, t instanceof Failure f ? Component.translatable(f.key, f.args)
                : Component.translatable("message.gdynworld.asset.failed", String.valueOf(t.getMessage())));
    }

    private static java.util.List<String> files() {
        Path root = com.gaodynasty.gdynworld.internal.pack.Packs.writable(com.gaodynasty.gdynworld.internal.pack.Packs.ASSETS);
        if (!Files.isDirectory(root)) {
            return java.util.List.of();
        }
        try (var walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .filter(s -> s.endsWith(".png") || s.endsWith(".geo.json") || s.endsWith(".ogg") || s.endsWith(".wav") || s.endsWith(".sound.json"))
                    .sorted().toList();
        } catch (IOException e) {
            return java.util.List.of();
        }
    }
}
