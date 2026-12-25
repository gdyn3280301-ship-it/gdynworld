package com.gaodynasty.gdynworld.internal.fx;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.logging.LogUtils;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * 脚本包里的着色器：放在包的 {@code shaders/} 下，{@code 名字.fsh}（必须）、{@code 名字.vsh}（可选，不写用内置的
 * {@code gdynworld:fx_quad}）、{@code 名字.json}（可选，不写由客户端按源码里声明的 uniform 生成）。子文件夹也行，ID 是 {@code 包ID:相对路径}。
 * 公共的 {@code .glsl} 用 {@code #include} 引用，可以引用依赖的包，见 {@link ShaderIncludes}。
 * <p>
 * 玩家进服时把全部源码发过去；之后每秒看一次文件，改了、加了、删了的只发那一个（公共文件改了，发用到它的）。客户端收到后热编译：成功替换，失败保留上一版并报错。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ShaderSync {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** 一份源码最多多大（字符）。 */
    public static final int MAX_SOURCE = 65536;
    private static final int WATCH_INTERVAL = 20;

    /** 一个着色器的源码（空字符串 = 没有这个文件）。{@code name} 是完整 ID（{@code 包ID:路径}），{@code removed} 表示删掉了。 */
    public record Source(String name, String fsh, String vsh, String json, boolean removed) {}

    private static final Map<String, Source> CURRENT = new LinkedHashMap<>();
    private static Map<Path, Long> lastStamp = Map.of();

    private ShaderSync() {}

    private static final com.gaodynasty.gdynworld.internal.pack.Packs.Watcher WATCH = com.gaodynasty.gdynworld.internal.pack.Packs.watcher();

    private static com.gaodynasty.gdynworld.internal.pack.Packs.Watcher watch() {
        return WATCH;
    }

    /**
     * 外置（脚本包里）的命名空间：不是原版、不是装了的模组。客户端用它判断一个着色器 ID 要不要等服务端发源码，
     * 不读资源包。
     */
    public static boolean external(String namespace) {
        return com.gaodynasty.gdynworld.internal.pack.Packs.externalNamespace(namespace);
    }

    /** 扫一遍目录：文件名 → 修改时间和大小（没变就不读内容）。只在服务端用的包也看：别的包可能引用它的公共文件。 */
    private static Map<Path, Long> stamp() {
        Map<Path, Long> out = new HashMap<>();
        for (var r : com.gaodynasty.gdynworld.internal.pack.Packs.roots(com.gaodynasty.gdynworld.internal.pack.Packs.SHADERS, false)) {
        Path root = r.dir();
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                String s = p.getFileName().toString();
                if (s.endsWith(".fsh") || s.endsWith(".vsh") || s.endsWith(".json") || s.endsWith(".glsl")) {
                    out.put(p, Files.getLastModifiedTime(p).toMillis() * 31 + Files.size(p));
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not scan script shaders", e);
        }
        }
        out.put(Path.of("packs"), (long) com.gaodynasty.gdynworld.internal.pack.Packs.active().hashCode());
        return out;
    }

    /** 读过的源码：文件 → 修改时间、大小和内容（太大的记成空串）。时间和大小没变就不再读。只在主线程用。 */
    private record Cached(long mtime, long size, String text) {}
    private static final Map<Path, Cached> TEXTS = new HashMap<>();
    /** 这一轮 {@link #rescan} 用到的文件，扫完把没用到的从 {@link #TEXTS} 去掉。 */
    private static final java.util.Set<Path> USED = new java.util.HashSet<>();

    private static String read(Path p) {
        try {
            if (!Files.isRegularFile(p)) {
                return "";
            }
            USED.add(p);
            long mtime = Files.getLastModifiedTime(p).toMillis(), size = Files.size(p);
            Cached last = TEXTS.get(p);
            if (last != null && last.mtime() == mtime && last.size() == size) {
                return last.text();
            }
            String s = Files.readString(p, StandardCharsets.UTF_8);
            if (s.length() > MAX_SOURCE) {
                LOGGER.warn("Script shader {} is larger than {} characters and is skipped", p, MAX_SOURCE);
                s = "";
            }
            TEXTS.put(p, new Cached(mtime, size, s));
            return s;
        } catch (IOException e) {
            LOGGER.warn("Could not read script shader {}", p, e);
            TEXTS.remove(p);
            return "";
        }
    }

    /** 引用展不开的着色器：ID → 原因。这些继续用上一版。 */
    private static final Map<String, String> ERRORS = new LinkedHashMap<>();

    private static final ShaderIncludes.Files FILES = new ShaderIncludes.Files() {
        @Override
        public String read(String pack, String path) {
            var p = com.gaodynasty.gdynworld.internal.pack.Packs.get(pack);
            if (p == null) return null;
            Path root = p.dir(com.gaodynasty.gdynworld.internal.pack.Packs.SHADERS), file = root.resolve(path).normalize();
            return inside(root, file) ? ShaderSync.read(file) : null;
        }

        @Override
        public String denied(String from, String pack, String path) {
            if (!com.gaodynasty.gdynworld.internal.pack.Packs.visibleFrom(from).contains(pack)) {
                return "add \"" + pack + "\" to \"depends\" or \"optionalDepends\" in the pack.json of '" + from + "'";
            }
            var p = com.gaodynasty.gdynworld.internal.pack.Packs.get(pack);
            return p == null || p.exported("shaders/" + path) ? null : "script pack '" + pack + "' does not export it";
        }
    };

    private static boolean inside(Path root, Path file) {
        if (!file.startsWith(root) || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        try {
            return file.toRealPath().startsWith(root.toRealPath());
        } catch (IOException e) {
            return false;
        }
    }

    /** 展不开的告诉在线的 OP。 */
    private static void report(ServerPlayer to, String name, String message) {
        if (to.hasPermissions(2)) {
            com.gaodynasty.gdynworld.api.script.Notices.send(to, com.gaodynasty.gdynworld.api.script.Notices.SHADERS, net.minecraft.network.chat.Component.translatable("shader.gdynworld.compile_failed", name, message)
                    .withStyle(net.minecraft.ChatFormatting.RED));
        }
    }

    /** 重新读所有源码，返回变了的（包括删掉的）。 */
    private static Map<String, Source> rescan() {
        Map<String, Source> now = new LinkedHashMap<>();
        USED.clear();
        Map<String, String> failed = new LinkedHashMap<>();
        for (var r : com.gaodynasty.gdynworld.internal.pack.Packs.roots(com.gaodynasty.gdynworld.internal.pack.Packs.SHADERS, true)) {
            Path root = r.dir();
            try (var walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    String file = p.getFileName().toString();
                    if (!file.endsWith(".fsh")) {
                        continue;
                    }
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    String name = r.namespace() + ":" + rel.substring(0, rel.length() - 4).toLowerCase(java.util.Locale.ROOT);
                    if (ResourceLocation.tryParse(name) == null) {
                        LOGGER.warn("Script shader {} has an invalid name (use a-z 0-9 _ - / .)", rel);
                        continue;
                    }
                    String base = rel.substring(0, rel.length() - 4);
                    try {
                        now.put(name, new Source(name, ShaderIncludes.expand(r.namespace(), rel, false, MAX_SOURCE, FILES),
                                ShaderIncludes.expand(r.namespace(), base + ".vsh", true, MAX_SOURCE, FILES),
                                read(root.resolve(base + ".json")), false));
                    } catch (ShaderIncludes.Failed e) {
                        failed.put(name, e.getMessage());
                        if (CURRENT.containsKey(name)) now.put(name, CURRENT.get(name));
                    }
                }
            } catch (IOException e) {
                LOGGER.warn("Could not scan script shaders", e);
            }
        }
        for (var e : failed.entrySet()) {
            if (e.getValue().equals(ERRORS.get(e.getKey()))) continue;
            LOGGER.warn("Script shader {}: {}", e.getKey(), e.getValue());
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) for (ServerPlayer player : server.getPlayerList().getPlayers()) report(player, e.getKey(), e.getValue());
        }
        ERRORS.clear();
        ERRORS.putAll(failed);
        TEXTS.keySet().retainAll(USED);
        USED.clear();
        Map<String, Source> changed = new LinkedHashMap<>();
        for (Source s : now.values()) {
            if (!Objects.equals(CURRENT.get(s.name()), s)) {
                changed.put(s.name(), s);
            }
        }
        for (String old : CURRENT.keySet()) {
            if (!now.containsKey(old)) {
                changed.put(old, new Source(old, "", "", "", true));
            }
        }
        CURRENT.clear();
        CURRENT.putAll(now);
        return changed;
    }

    @SubscribeEvent
    static void onStarted(ServerStartedEvent event) {
        lastStamp = stamp();
        rescan();
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            for (Source s : CURRENT.values()) {
                PacketDistributor.sendToPlayer(player, new Payload(s));
            }
            ERRORS.forEach((name, message) -> report(player, name, message));
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % WATCH_INTERVAL != 7 || !watch().changed()) {
            return;   // 系统通知目录变了才看
        }
        Map<Path, Long> now = stamp();
        if (now.equals(lastStamp)) {
            return;
        }
        publish(now);
    }

    public static void refresh() {
        publish(stamp());
    }

    private static void publish(Map<Path, Long> now) {
        lastStamp = now;
        for (Source s : rescan().values()) {
            LOGGER.info("Script shader {} {}", s.name(), s.removed() ? "removed" : "changed, sending to players");
            PacketDistributor.sendToAllPlayers(new Payload(s));
        }
    }

    /**
     * OP 试着色器：{@code /lordera shader play <id> [半径] [秒数] [ground|billboard|screen]}，在自己脚下放；
     * {@code /lordera shader list} 列出服务端的着色器。
     */
    @SubscribeEvent
    static void onCommands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        var shapes = com.mojang.brigadier.arguments.StringArgumentType.word();
        // /lordera modelfx <名字>：给最近（16 格内）的 NPC 试模型效果
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("lordera")
                .then(net.minecraft.commands.Commands.literal("modelfx").requires(src -> src.hasPermission(2))
                        .then(net.minecraft.commands.Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(MODEL_FX, b))
                                .executes(c -> modelFx(c.getSource().getPlayerOrException(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "name"))))));
        // /lordera vfx <ID>：试组合特效（主体是自己，落点在面前 5 格，闪电从落点上空 25 格劈下）
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("lordera")
                .then(net.minecraft.commands.Commands.literal("vfx").requires(src -> src.hasPermission(2))
                        .then(net.minecraft.commands.Commands.argument("id", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(com.gaodynasty.gdynworld.api.script.Vfx.ids(), b))
                                .executes(c -> vfx(c.getSource().getPlayerOrException(),
                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "id").toString())))));
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("lordera")
                .then(net.minecraft.commands.Commands.literal("shader").requires(src -> src.hasPermission(2))
                        .then(net.minecraft.commands.Commands.literal("list").executes(c -> {
                            c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.translatable("shader.gdynworld.list",
                                    CURRENT.isEmpty() ? "-" : String.join(", ", CURRENT.keySet())), false);
                            return CURRENT.size();
                        }))
                        .then(net.minecraft.commands.Commands.literal("play")
                                .then(net.minecraft.commands.Commands.argument("id", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                        .executes(c -> play(c, 3, 1.5, "ground"))
                                        .then(net.minecraft.commands.Commands.argument("radius", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.1, 64))
                                                .executes(c -> play(c, com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "radius"), 1.5, "ground"))
                                                .then(net.minecraft.commands.Commands.argument("seconds", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.05, 600))
                                                        .executes(c -> play(c, com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "radius"),
                                                                com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "seconds"), "ground"))
                                                        .then(net.minecraft.commands.Commands.argument("shape", shapes)
                                                                .executes(c -> play(c, com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "radius"),
                                                                        com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "seconds"),
                                                                        com.mojang.brigadier.arguments.StringArgumentType.getString(c, "shape"))))))))));
    }

    private static final java.util.List<String> MODEL_FX = java.util.List.of("flash", "frozen", "dissolve", "outline", "stone", "ghost", "poison", "clear");
    private static final java.util.Map<java.util.UUID, java.util.List<Long>> TEST_FX = new java.util.HashMap<>();

    private static int modelFx(ServerPlayer p, String name) {
        var npcs = p.serverLevel().getEntitiesOfClass(com.gaodynasty.gdynworld.internal.npc.GdynNpc.class, p.getBoundingBox().inflate(16));
        if (npcs.isEmpty()) {
            return 0;
        }
        npcs.sort(java.util.Comparator.comparingDouble(n -> n.distanceToSqr(p)));
        var npc = npcs.get(0);
        long h = switch (name) {
            case "flash" -> com.gaodynasty.gdynworld.api.script.ModelFx.flash(npc);
            case "frozen" -> com.gaodynasty.gdynworld.api.script.ModelFx.frozen(npc, 4);
            case "dissolve" -> com.gaodynasty.gdynworld.api.script.ModelFx.dissolve(npc, 2, 0xFF7A1A);
            case "outline" -> com.gaodynasty.gdynworld.api.script.ModelFx.outline(npc, 0xFFD60A);
            case "stone" -> com.gaodynasty.gdynworld.api.script.ModelFx.stone(npc, 5);
            case "ghost" -> com.gaodynasty.gdynworld.api.script.ModelFx.ghost(npc, 5, 0x7FDBFF);
            case "poison" -> com.gaodynasty.gdynworld.api.script.ModelFx.tint(npc, 5, 0x34C759, 0.5);
            case "clear" -> {   // 撤掉之前用命令挂的一直生效的（描边）
                for (long old : TEST_FX.getOrDefault(npc.getUUID(), java.util.List.of())) {
                    com.gaodynasty.gdynworld.api.script.ModelFx.remove(npc, old);
                }
                TEST_FX.remove(npc.getUUID());
                yield 0;
            }
            default -> -1;
        };
        if (h > 0) {
            TEST_FX.computeIfAbsent(npc.getUUID(), k -> new java.util.ArrayList<>()).add(h);
        }
        return h >= 0 ? 1 : 0;
    }

    private static int vfx(ServerPlayer p, String id) {
        var level = p.serverLevel();
        var at = p.position().add(p.getLookAngle().multiply(1, 0, 1).normalize().scale(5));
        var near = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, p.getBoundingBox().inflate(16), e -> e != p);
        near.sort(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(p)));
        var args = com.gaodynasty.gdynworld.api.script.Vfx.args(p).at(at).from(at.add(0, 25, 0)).to(at)
                .radius(4).seconds(3).color(0x8E5BFF).target(near.isEmpty() ? null : near.get(0));
        var h = com.gaodynasty.gdynworld.api.script.Vfx.play(id, args);
        if (h.playing()) {
            com.gaodynasty.gdynworld.api.script.Gdyn.later(level, 100, h::stop);   // 一直挂着的，5 秒后撤掉
        }
        return 1;
    }

    private static int play(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c, double radius, double seconds,
                            String shape) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        String id = net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "id").toString();
        com.gaodynasty.gdynworld.api.script.Shaders.Look look = switch (shape) {
            case "billboard" -> com.gaodynasty.gdynworld.api.script.Shaders.billboard(radius).y(1.2);
            case "screen" -> com.gaodynasty.gdynworld.api.script.Shaders.screen();
            default -> com.gaodynasty.gdynworld.api.script.Shaders.ground(radius);
        };
        look.seconds(seconds).color(0x8E5BFF);
        if (shape.equals("screen")) {
            com.gaodynasty.gdynworld.api.script.Shaders.screen(player, id, look);
        } else {
            com.gaodynasty.gdynworld.api.script.Shaders.at(player.serverLevel(), player.position(), id, look);
        }
        return 1;
    }

    /** 服务端 → 客户端：一个着色器的源码（或者删掉了）。 */
    public record Payload(Source source) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "shader_source"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Payload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeUtf(p.source.name(), 256);
                    buf.writeBoolean(p.source.removed());
                    buf.writeUtf(p.source.fsh(), MAX_SOURCE);
                    buf.writeUtf(p.source.vsh(), MAX_SOURCE);
                    buf.writeUtf(p.source.json(), MAX_SOURCE);
                },
                buf -> {
                    String name = buf.readUtf(256);
                    boolean removed = buf.readBoolean();
                    return new Payload(new Source(name, buf.readUtf(MAX_SOURCE), buf.readUtf(MAX_SOURCE), buf.readUtf(MAX_SOURCE), removed));
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Payload p, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.fx.ShaderFx.receive(p.source()));
        }
    }
}
