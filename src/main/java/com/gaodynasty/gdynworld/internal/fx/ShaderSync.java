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
 * 服务端写的着色器：放在 {@code <游戏目录>/gdynworld/shaders/} 下，{@code 名字.fsh}（必须）、{@code 名字.vsh}（可选，不写用内置的
 * {@code gdynworld:fx_quad}）、{@code 名字.json}（可选，不写由客户端按源码里声明的 uniform 生成）。子文件夹也行，ID 是 {@code server:相对路径}。
 * <p>
 * 玩家进服时把全部源码发过去；之后每秒看一次文件，改了、加了、删了的只发那一个。客户端收到后热编译：成功替换，失败保留上一版并报错。
 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ShaderSync {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String NAMESPACE = "server";
    /** 一份源码最多多大（字符）。 */
    private static final int MAX_SOURCE = 65536;
    private static final int WATCH_INTERVAL = 20;

    /** 一个着色器的源码（空字符串 = 没有这个文件）。{@code removed} 表示删掉了。 */
    public record Source(String name, String fsh, String vsh, String json, boolean removed) {}

    private static final Map<String, Source> CURRENT = new LinkedHashMap<>();
    private static Map<Path, Long> lastStamp = Map.of();

    private ShaderSync() {}

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("gdynworld").resolve("shaders");
    }

    /** 扫一遍目录：文件名 → 修改时间和大小（没变就不读内容）。 */
    private static Map<Path, Long> stamp() {
        Map<Path, Long> out = new HashMap<>();
        Path root = root();
        if (!Files.isDirectory(root)) {
            return out;
        }
        try (var walk = Files.walk(root)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                String s = p.getFileName().toString();
                if (s.endsWith(".fsh") || s.endsWith(".vsh") || s.endsWith(".json")) {
                    out.put(p, Files.getLastModifiedTime(p).toMillis() * 31 + Files.size(p));
                }
            }
        } catch (IOException e) {
            LOGGER.warn("Could not scan script shaders", e);
        }
        return out;
    }

    private static String read(Path p) {
        try {
            if (!Files.isRegularFile(p)) {
                return "";
            }
            String s = Files.readString(p, StandardCharsets.UTF_8);
            if (s.length() > MAX_SOURCE) {
                LOGGER.warn("Script shader {} is larger than {} characters and is skipped", p, MAX_SOURCE);
                return "";
            }
            return s;
        } catch (IOException e) {
            LOGGER.warn("Could not read script shader {}", p, e);
            return "";
        }
    }

    /** 重新读所有源码，返回变了的（包括删掉的）。 */
    private static Map<String, Source> rescan() {
        Path root = root();
        Map<String, Source> now = new LinkedHashMap<>();
        if (Files.isDirectory(root)) {
            try (var walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk::iterator) {
                    String file = p.getFileName().toString();
                    if (!file.endsWith(".fsh")) {
                        continue;
                    }
                    String rel = root.relativize(p).toString().replace('\\', '/');
                    String name = rel.substring(0, rel.length() - 4).toLowerCase(java.util.Locale.ROOT);
                    if (!ResourceLocation.isValidPath(name)) {
                        LOGGER.warn("Script shader {} has an invalid name (use a-z 0-9 _ - / .)", rel);
                        continue;
                    }
                    String base = p.toString().substring(0, p.toString().length() - 4);
                    now.put(name, new Source(name, read(p), read(Path.of(base + ".vsh")), read(Path.of(base + ".json")), false));
                }
            } catch (IOException e) {
                LOGGER.warn("Could not scan script shaders", e);
            }
        }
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
        }
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % WATCH_INTERVAL != 7) {
            return;
        }
        Map<Path, Long> now = stamp();
        if (now.equals(lastStamp)) {
            return;
        }
        lastStamp = now;
        for (Source s : rescan().values()) {
            LOGGER.info("Script shader {}:{} {}", NAMESPACE, s.name(), s.removed() ? "removed" : "changed, sending to players");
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
        // /lordera vfx <名字>：在自己身上试组合特效
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("lordera")
                .then(net.minecraft.commands.Commands.literal("vfx").requires(src -> src.hasPermission(2))
                        .then(net.minecraft.commands.Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(VFX, b))
                                .executes(c -> vfx(c.getSource().getPlayerOrException(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "name"))))));
        event.getDispatcher().register(net.minecraft.commands.Commands.literal("lordera")
                .then(net.minecraft.commands.Commands.literal("shader").requires(src -> src.hasPermission(2))
                        .then(net.minecraft.commands.Commands.literal("list").executes(c -> {
                            c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.translatable("shader.gdynworld.list",
                                    CURRENT.isEmpty() ? "-" : String.join(", ", CURRENT.keySet().stream().map(n -> NAMESPACE + ":" + n).toList())), false);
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

    private static final java.util.List<String> VFX = java.util.List.of("charge", "slam", "explosion", "lightning", "beam", "slash",
            "teleport", "circle", "shield", "aura", "heat", "shake");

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

    private static int vfx(ServerPlayer p, String name) {
        var level = p.serverLevel();
        var at = p.position().add(p.getLookAngle().multiply(1, 0, 1).normalize().scale(5));
        switch (name) {
            case "charge" -> com.gaodynasty.gdynworld.api.script.Vfx.charge(p, 2, 0x8E5BFF);
            case "slam" -> com.gaodynasty.gdynworld.api.script.Vfx.slam(level, at, 6, 0xFF453A);
            case "explosion" -> com.gaodynasty.gdynworld.api.script.Vfx.explosion(level, at, 3, 0xFF8A1A);
            case "lightning" -> com.gaodynasty.gdynworld.api.script.Vfx.lightning(level, at.add(0, 25, 0), at, 0xB8E1FF);
            case "beam" -> com.gaodynasty.gdynworld.api.script.Vfx.beam(level, p.getEyePosition(), at.add(0, 0.5, 0), 1.5, 0xFF2D55);
            case "slash" -> com.gaodynasty.gdynworld.api.script.Vfx.slash(p, 4, 0xFFFFFF);
            case "teleport" -> com.gaodynasty.gdynworld.api.script.Vfx.teleport(p, at, 0xB86BFF);
            case "circle" -> com.gaodynasty.gdynworld.api.script.Vfx.magicCircle(level, at, 5, 4, 0xFFD60A);
            case "shield" -> com.gaodynasty.gdynworld.api.script.Shaders.on(p, "gdynworld:shield",
                    com.gaodynasty.gdynworld.api.script.Shaders.billboard(1.6).seconds(5).y(1).color(0x4DB8FF));
            case "aura" -> com.gaodynasty.gdynworld.api.script.Shaders.on(p, "gdynworld:magic_circle",
                    com.gaodynasty.gdynworld.api.script.Shaders.ground(2.5).seconds(5).color(0x34C759).param(0, 0.25));
            case "heat" -> com.gaodynasty.gdynworld.api.script.Shaders.at(level, at.add(0, 1, 0), "gdynworld:heat_haze",
                    com.gaodynasty.gdynworld.api.script.Shaders.billboard(2).seconds(5).param(0, 6));
            case "shake" -> com.gaodynasty.gdynworld.api.script.Vfx.shake(level, p.position(), 10, 0.6, 14);
            default -> {
                return 0;
            }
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
