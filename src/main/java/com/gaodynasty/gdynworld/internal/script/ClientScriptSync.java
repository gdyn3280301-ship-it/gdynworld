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
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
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
    private static final int MAX_TOTAL = ClientManifest.MAX_TOTAL;
    private static final int MAX_FILES = ClientManifest.MAX_FILES;
    private static final int WATCH_INTERVAL = 20;
    @org.jetbrains.annotations.Nullable
    private static long lastStamp;
    /** {@link #current} 是按哪个目录时间戳读的。 */
    private static long releaseStamp;
    private static int sequence;
    private static final int RETRIES = 2, TIMEOUT_TICKS = 20 * 45;
    record Release(Map<String, String> files, ClientManifest manifest) {}
    record Pending(int batch, Release release, int attempt, int started) {
        boolean expired(int tick) { return tick - started >= TIMEOUT_TICKS; }
        boolean canRetry() { return attempt < RETRIES; }
        boolean matches(Receipt receipt) { return receipt.batch == batch; }
        boolean needsFullSync(Receipt receipt) {
            return receipt.state == State.INVALID || (receipt.state == State.READY
                    && (receipt.errors != 0 || !release.manifest.version().equals(receipt.active)));
        }
    }
    private static final Map<java.util.UUID, Pending> waiting = new java.util.HashMap<>();
    private static final Map<java.util.UUID, ClientManifest> confirmed = new java.util.HashMap<>();
    private static Release current;
    private static final Map<java.util.UUID, net.minecraft.network.chat.Component> reports = new java.util.HashMap<>();

    static int delivery(net.minecraft.commands.CommandSourceStack source) {
        var server = source.getServer();
        var online = server.getPlayerList().getPlayers();
        int ready = 0;
        for (var player : online) {
            var id = player.getUUID();
            var pending = waiting.get(id);
            if (pending != null) {
                source.sendSystemMessage(net.minecraft.network.chat.Component.translatable("message.gdynworld.sync.waiting",
                        player.getScoreboardName(), shortId(pending.release.manifest.version()), pending.attempt,
                        (server.getTickCount() - pending.started) / 20));
            } else {
                source.sendSystemMessage(reports.getOrDefault(id, net.minecraft.network.chat.Component.translatable(
                        "message.gdynworld.sync.unknown", player.getScoreboardName())));
                if (current != null && current.manifest.equals(confirmed.get(id))) ready++;
            }
        }
        source.sendSystemMessage(net.minecraft.network.chat.Component.translatable("message.gdynworld.sync.summary",
                current == null ? "-" : shortId(current.manifest.version()), ready, online.size()));
        return ready;
    }

    static int resend(net.minecraft.commands.CommandSourceStack source, ServerPlayer player) {
        try {
            var release = readRelease();
            confirmed.remove(player.getUUID());
            send(player, release, 0);
            source.sendSystemMessage(net.minecraft.network.chat.Component.translatable("message.gdynworld.sync.resent",
                    player.getScoreboardName(), shortId(release.manifest.version())));
            return 1;
        } catch (RuntimeException ex) {
            LogUtils.getLogger().warn("Could not resend client scripts", ex);
            source.sendFailure(net.minecraft.network.chat.Component.translatable("message.gdynworld.sync.resend_failed"));
            return 0;
        }
    }

    /** 进服、重发用：目录变了由 {@link #onServerTick} 的文件监听发现并重新发布，这里不读目录。 */
    private static Release readRelease() {
        return current != null ? current : readRelease(ScriptFiles.stamp(com.gaodynasty.gdynworld.internal.pack.Packs.CLIENT_SCRIPTS, true));
    }

    /** 按修改时间戳判断：没变就复用上次的清单，不读文件、不算哈希。 */
    private static Release readRelease(long stamp) {
        if (current != null && stamp == releaseStamp) return current;
        var files = Map.copyOf(snapshot());
        if (current == null || !current.files.equals(files)) current = new Release(files, ClientManifest.of(files));
        releaseStamp = stamp;
        return current;
    }

    private ClientScriptSync() {}

    private static final com.gaodynasty.gdynworld.internal.pack.Packs.Watcher WATCH = com.gaodynasty.gdynworld.internal.pack.Packs.watcher();

    private static com.gaodynasty.gdynworld.internal.pack.Packs.Watcher watch() {
        return WATCH;
    }

    @SubscribeEvent
    static void onServerStarted(ServerStartedEvent event) {
        reports.clear();
        waiting.clear();
        confirmed.clear();
        current = null;
        TEXTS.clear();
        lastStamp = ScriptFiles.stamp(com.gaodynasty.gdynworld.internal.pack.Packs.CLIENT_SCRIPTS, true);
        watch().changed();
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % WATCH_INTERVAL != 0) return;
        if (watch().changed() && ScriptFiles.stamp(com.gaodynasty.gdynworld.internal.pack.Packs.CLIENT_SCRIPTS, true) != lastStamp) {
            try {
                broadcast(server);
            } catch (UncheckedIOException e) {
                LogUtils.getLogger().warn("Could not synchronize client scripts", e);
            }
        }
        for (var player : server.getPlayerList().getPlayers()) {
            Pending pending = waiting.get(player.getUUID());
            if (pending != null && pending.expired(server.getTickCount()))
                retry(player, pending);
        }
    }

    public static void broadcast(MinecraftServer server) {
        lastStamp = ScriptFiles.stamp(com.gaodynasty.gdynworld.internal.pack.Packs.CLIENT_SCRIPTS, true);
        Release release = readRelease(lastStamp);
        for (var player : server.getPlayerList().getPlayers()) send(player, release, 0);
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            confirmed.remove(player.getUUID());
            try {
                send(player, readRelease(), 0);
            } catch (UncheckedIOException e) {
                LogUtils.getLogger().warn("Could not synchronize client scripts", e);
                notifyOps(player, "timeout", "-", "-", 0, 1);
            }
        }
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            reports.remove(player.getUUID());
            waiting.remove(player.getUUID());
            confirmed.remove(player.getUUID());
        }
    }

    private static void send(ServerPlayer player, Release release, int attempt) {
        var uuid = player.getUUID();
        // 上一批仍在途时，客户端可能已经切换，不能假设它还持有旧基线。
        ClientManifest base = waiting.containsKey(uuid) || attempt != 0 ? null : confirmed.get(uuid);
        var changed = release.manifest.hashes().entrySet().stream()
                .filter(e -> base == null || !e.getValue().equals(base.hashes().get(e.getKey())))
                .map(Map.Entry::getKey).toList();
        int batch = ++sequence;
        waiting.put(uuid, new Pending(batch, release, attempt, player.server.getTickCount()));
        PacketDistributor.sendToPlayer(player, new Offer(batch, release.manifest, changed.size()));
        for (String path : changed) {
            PacketDistributor.sendToPlayer(player, new Snapshot(batch, path, release.files.get(path)));
        }
    }

    private static void retry(ServerPlayer player, Pending pending) {
        confirmed.remove(player.getUUID());
        if (pending.canRetry()) {
            send(player, pending.release, pending.attempt + 1);
        } else {
            waiting.remove(player.getUUID());
            notifyOps(player, "timeout", pending.release.manifest.version(), "-", 0, 1);
        }
    }

    public enum State { READY, LOCAL, FAILED, INVALID }

    private static void notifyOps(ServerPlayer player, String state, String target, String active, int count, int errors) {
        LogUtils.getLogger().info("Client scripts {} {} target={} active={} loaded={} errors={}",
                player.getScoreboardName(), state, target, active, count, errors);
        var message = net.minecraft.network.chat.Component.translatable("message.gdynworld.sync." + state,
                player.getScoreboardName(), shortId(target), shortId(active), count, errors)
                .withStyle(errors > 0 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GRAY);
        reports.put(player.getUUID(), message);
        if (errors == 0) return;   // 成功只记进 /lordera scripts delivery，失败和超时才提醒
        for (var op : player.server.getPlayerList().getPlayers()) {
            if (op == player || op.hasPermissions(2)) op.sendSystemMessage(message);
        }
    }

    private static String shortId(String hash) { return hash.substring(0, Math.min(10, hash.length())); }

    public record Receipt(int batch, String active, int count, int errors, State state) implements CustomPacketPayload {
        public static final Type<Receipt> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "client_script_receipt"));
        public static final StreamCodec<FriendlyByteBuf, Receipt> CODEC = StreamCodec.of(
                (b, r) -> {
                    b.writeVarInt(r.batch);
                    b.writeUtf(r.active, 64);
                    b.writeVarInt(r.count);
                    b.writeVarInt(r.errors);
                    b.writeEnum(r.state);
                }, b -> new Receipt(b.readVarInt(), b.readUtf(64), b.readVarInt(), b.readVarInt(), b.readEnum(State.class)));

        @Override public Type<Receipt> type() { return TYPE; }

        public static void handle(Receipt r, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player) || r.count < 0 || r.errors < 0
                        || !(r.active.equals("-") || r.active.matches("[0-9a-f]{64}"))) return;
                var id = player.getUUID();
                Pending pending = waiting.get(id);
                if (pending == null || !pending.matches(r)) return;
                var target = pending.release.manifest;
                if (pending.needsFullSync(r)) {
                    retry(player, pending);
                    return;
                }
                waiting.remove(id);
                if (r.state == State.READY) confirmed.put(id, target);
                else confirmed.remove(id);
                notifyOps(player, r.state.name().toLowerCase(java.util.Locale.ROOT),
                        target.version(), r.active, r.count, r.errors);
            });
        }
    }

    public record Offer(int batch, ClientManifest manifest, int changed) implements CustomPacketPayload {
        public static final Type<Offer> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "client_script_offer"));
        public static final StreamCodec<FriendlyByteBuf, Offer> CODEC = StreamCodec.of((b, o) -> {
            b.writeVarInt(o.batch);
            b.writeUtf(o.manifest.version(), 64);
            b.writeVarInt(o.changed);
            b.writeVarInt(o.manifest.hashes().size());
            o.manifest.hashes().forEach((path, hash) -> {
                b.writeUtf(path, 240);
                b.writeUtf(hash, 64);
            });
        }, b -> {
            int batch = b.readVarInt();
            String version = b.readUtf(64);
            int changed = b.readVarInt(), count = b.readVarInt();
            if (count < 0 || count > MAX_FILES || changed < 0 || changed > count)
                throw new IllegalArgumentException("Invalid client script counts");
            var files = new TreeMap<String, String>();
            for (int i = 0; i < count; ++i)
                if (files.put(b.readUtf(240), b.readUtf(64)) != null) throw new IllegalArgumentException("Duplicate script");
            return new Offer(batch, new ClientManifest(files, version), changed);
        });
        @Override public Type<Offer> type() { return TYPE; }
        public static void handle(Offer offer, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.script.ClientScripts.receiveOffer(offer));
        }
    }

    /** 读过的源码：文件 → 修改时间、大小和内容。时间和大小没变就不再读。只在主线程用。 */
    private record Cached(long mtime, long size, String text) {}
    private static final Map<java.nio.file.Path, Cached> TEXTS = new java.util.HashMap<>();

    /** 所有要发给客户端的包的客户端脚本，路径是「包ID/相对路径」。没改的文件（时间和大小相同）用上次读到的内容。 */
    private static Map<String, String> snapshot() {
        var files = new TreeMap<String, String>();
        var seen = new java.util.HashSet<java.nio.file.Path>();
        long bytes = 0;
        for (var r : com.gaodynasty.gdynworld.internal.pack.Packs.roots(com.gaodynasty.gdynworld.internal.pack.Packs.CLIENT_SCRIPTS, true)) {
        var root = r.dir();
        try (var walk = Files.walk(root)) {
            for (var file : (Iterable<java.nio.file.Path>) walk::iterator) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !file.toString().endsWith(".java")
                        || ScriptFiles.isIgnored(root, file)) {
                    continue;
                }
                String path = r.namespace() + "/" + root.relativize(file).toString().replace('\\', '/');
                long length = Files.size(file);
                bytes += length;
                if (path.length() > 240 || length > ScriptImports.TEXT_LIMIT || bytes > MAX_TOTAL || files.size() >= MAX_FILES) {
                    throw new IOException("Client script snapshot limit exceeded at " + path);
                }
                long mtime = Files.getLastModifiedTime(file).toMillis();
                Cached last = TEXTS.get(file);
                if (last == null || last.mtime() != mtime || last.size() != length) {
                    last = new Cached(mtime, length, Files.readString(file));
                    TEXTS.put(file, last);
                }
                seen.add(file);
                files.put(path, last.text());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        }
        TEXTS.keySet().retainAll(seen);
        return files;
    }

    public record Snapshot(int batch, String path, String text) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(GdynWorld.MOD_ID, "client_script_snapshot"));
        public static final StreamCodec<FriendlyByteBuf, Snapshot> STREAM_CODEC = StreamCodec.of(
                (buf, value) -> {
                    buf.writeVarInt(value.batch());
                    buf.writeUtf(value.path(), 240);
                    buf.writeUtf(value.text(), ScriptImports.TEXT_LIMIT);
                },
                buf -> new Snapshot(buf.readVarInt(), buf.readUtf(240), buf.readUtf(ScriptImports.TEXT_LIMIT)));

        @Override
        public Type<Snapshot> type() {
            return TYPE;
        }

        public static void handle(Snapshot payload, IPayloadContext context) {
            context.enqueueWork(() -> com.gaodynasty.gdynworld.internal.client.script.ClientScripts.receiveSnapshot(payload));
        }
    }
}
