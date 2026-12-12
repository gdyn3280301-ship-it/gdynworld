package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.GdynWorld;
import com.mojang.logging.LogUtils;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.Map;
import java.util.TreeMap;

/** 客户端源码按连接发送；客户端只加载本机明确授权的服务器的源码。 */
@EventBusSubscriber(modid = GdynWorld.MOD_ID)
public final class ClientScriptSync {
    public static final int MAX_TOTAL = 16 * 1024 * 1024;
    public static final int MAX_FILES = 128;

    private ClientScriptSync() {}

    public static void broadcast(MinecraftServer server) {
        var players = server.getPlayerList().getPlayers();
        if (!players.isEmpty()) {
            var files = snapshot();
            Snapshot begin = new Snapshot("", "begin");
            Snapshot end = new Snapshot("", "end");
            for (var player : players) {
                send(player, files, begin, end);
            }
        }
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            try {
                send(player, snapshot(), new Snapshot("", "begin"), new Snapshot("", "end"));
            } catch (UncheckedIOException e) {
                LogUtils.getLogger().warn("Could not synchronize external client scripts", e);
            }
        }
    }

    private static void send(ServerPlayer player, Map<String, String> files, Snapshot begin, Snapshot end) {
        PacketDistributor.sendToPlayer(player, begin);
        files.forEach((path, text) -> PacketDistributor.sendToPlayer(player, new Snapshot(path, text)));
        PacketDistributor.sendToPlayer(player, end);
    }

    private static Map<String, String> snapshot() {
        var root = ClientScriptLoader.root();
        var files = new TreeMap<String, String>();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return files;
        }
        long bytes = 0;
        try (var walk = Files.walk(root)) {
            for (var file : (Iterable<java.nio.file.Path>) walk::iterator) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !file.toString().endsWith(".java")
                        || ScriptFiles.isIgnored(root, file)) {
                    continue;
                }
                String path = root.relativize(file).toString().replace('\\', '/');
                long length = Files.size(file);
                bytes += length;
                if (path.length() > 240 || length > ScriptImports.TEXT_LIMIT || bytes > MAX_TOTAL || files.size() >= MAX_FILES) {
                    throw new IOException("Client script snapshot limit exceeded at " + path);
                }
                files.put(path, Files.readString(file));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return files;
    }

    public record Snapshot(String path, String text) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "client_script_snapshot"));
        public static final StreamCodec<FriendlyByteBuf, Snapshot> STREAM_CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeUtf(value.path(), 240);
                    buf.writeUtf(value.text(), ScriptImports.TEXT_LIMIT);
                },
                buf -> new Snapshot(buf.readUtf(240), buf.readUtf(ScriptImports.TEXT_LIMIT)));

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }

        public static void handle(Snapshot payload, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.script.ClientScripts.receiveSnapshot(payload));
        }
    }
}
