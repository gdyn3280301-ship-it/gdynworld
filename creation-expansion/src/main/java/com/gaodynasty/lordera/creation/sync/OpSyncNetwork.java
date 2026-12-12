package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.FileMeta;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.gaodynasty.lordera.creation.sync.OpSyncHistory.Outcome;
import com.gaodynasty.lordera.creation.sync.OpSyncHistory.Version;
import com.mojang.logging.LogUtils;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;


public final class OpSyncNetwork {
    static final int MAX_BYTES = 960 * 1024;
    static final int MAX_ENTRIES = 64;
    private static final int PULL_BYTES = 900 * 1024;
    private static final int SLICE_BYTES = 880 * 1024;
    private static final OpSyncFiles.ManifestHashes MANIFEST_HASHES = new OpSyncFiles.ManifestHashes();

    private OpSyncNetwork() {}

    interface Message extends CustomPacketPayload {
        int id();
    }

    record ManifestReq(int id) implements Message {
        static final Type<ManifestReq> TYPE = payload("manifest_req");
        @Override public Type<ManifestReq> type() { return TYPE; }
    }

    record ManifestResp(int id, int rev, List<FileMeta> files, boolean done) implements Message {
        static final Type<ManifestResp> TYPE = payload("manifest_resp");
        @Override public Type<ManifestResp> type() { return TYPE; }
    }

    record PullReq(int id, int rev, List<FileMeta> files) implements Message {
        static final Type<PullReq> TYPE = payload("pull_req");
        @Override public Type<PullReq> type() { return TYPE; }
    }

    record Slice(Key key, int offset, byte[] content) {}

    record PullResp(int id, int rev, List<Slice> slices, boolean done) implements Message {
        static final Type<PullResp> TYPE = payload("pull_resp");
        @Override public Type<PullResp> type() { return TYPE; }
    }

    record PushChange(Key key, @Nullable String expectedServerHash, @Nullable byte[] content) {
        PushChange {
            if (expectedServerHash != null && !OpSyncFiles.isHash(expectedServerHash)) {
                throw new IllegalArgumentException("Invalid expected hash for " + key);
            }
        }
    }

    record PushFragment(Key key, @Nullable String expectedServerHash, int fileLength, int offset, byte[] content) {
        PushFragment {
            if (expectedServerHash != null && !OpSyncFiles.isHash(expectedServerHash)) {
                throw new IllegalArgumentException("Invalid expected hash for " + key);
            }
        }
    }

    record PushReq(int id, boolean force, UUID transferId, int partIndex, int partCount, List<PushFragment> fragments) implements Message {
        static final Type<PushReq> TYPE = payload("push_req");
        @Override public Type<PushReq> type() { return TYPE; }
    }

    record PushResp(int id, boolean ok, int rev, String code, List<String> errors, int moreErrors) implements Message {
        static final Type<PushResp> TYPE = payload("push_resp");
        @Override public Type<PushResp> type() { return TYPE; }
    }

    record LogReq(int id) implements Message {
        static final Type<LogReq> TYPE = payload("log_req");
        @Override public Type<LogReq> type() { return TYPE; }
    }

    record LogResp(int id, int rev, List<Version> history) implements Message {
        static final Type<LogResp> TYPE = payload("log_resp");
        @Override public Type<LogResp> type() { return TYPE; }
    }

    record RollbackReq(int id, int rev) implements Message {
        static final Type<RollbackReq> TYPE = payload("rollback_req");
        @Override public Type<RollbackReq> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToServer(ManifestReq.TYPE, codec((b, p) -> b.writeVarInt(p.id()), b -> new ManifestReq(b.readVarInt())),
                (p, ctx) -> server(p, ctx, OpSyncNetwork::manifest));
        registrar.playToClient(ManifestResp.TYPE, codec((b, p) -> {
            revision(b, p, p.rev());
            list(b, p.files(), OpSyncNetwork::meta);
            b.writeBoolean(p.done());
        }, b -> new ManifestResp(b.readVarInt(), b.readVarInt(), list(b, OpSyncNetwork::meta), b.readBoolean())), OpSyncNetwork::client);
        registrar.playToServer(PullReq.TYPE, codec((b, p) -> {
            revision(b, p, p.rev());
            list(b, p.files(), OpSyncNetwork::meta);
        }, b -> new PullReq(b.readVarInt(), b.readVarInt(), list(b, OpSyncNetwork::meta))),
                (p, ctx) -> server(p, ctx, OpSyncNetwork::pull));
        registrar.playToClient(PullResp.TYPE, codec((b, p) -> {
            revision(b, p, p.rev());
            list(b, p.slices(), (buf, slice) -> {
                key(buf, slice.key());
                buf.writeVarInt(slice.offset());
                buf.writeByteArray(slice.content());
            });
            b.writeBoolean(p.done());
        }, b -> new PullResp(b.readVarInt(), b.readVarInt(), list(b,
                buf -> new Slice(key(buf), buf.readVarInt(), bytes(buf, SLICE_BYTES))), b.readBoolean())), OpSyncNetwork::client);
        registrar.playToServer(PushReq.TYPE, pushCodec(), (p, ctx) -> server(p, ctx, OpSyncNetwork::push));
        registrar.playToClient(PushResp.TYPE, codec((b, p) -> {
            revision(b, p, p.rev());
            b.writeBoolean(p.ok());
            b.writeUtf(p.code(), 32);
            list(b, p.errors(), (buf, error) -> buf.writeUtf(error, 2048));
            b.writeVarInt(p.moreErrors());
        }, b -> {
            int id = b.readVarInt();
            int rev = b.readVarInt();
            return new PushResp(id, b.readBoolean(), rev, b.readUtf(32), list(b, buf -> buf.readUtf(2048)), b.readVarInt());
        }), OpSyncNetwork::client);
        registrar.playToServer(LogReq.TYPE, codec((b, p) -> b.writeVarInt(p.id()), b -> new LogReq(b.readVarInt())),
                (p, ctx) -> server(p, ctx, OpSyncNetwork::log));
        registrar.playToClient(LogResp.TYPE, codec((b, p) -> {
            revision(b, p, p.rev());
            list(b, p.history(), (buf, v) -> {
                buf.writeVarInt(v.rev());
                buf.writeLong(v.timestampMs());
                buf.writeUtf(v.authorName(), 64);
                buf.writeVarInt(v.summaryCount());
                buf.writeUtf(v.action(), 16);
            });
        }, b -> new LogResp(b.readVarInt(), b.readVarInt(), list(b, buf -> new Version(
                buf.readVarInt(), buf.readLong(), buf.readUtf(64), buf.readVarInt(), buf.readUtf(16))))), OpSyncNetwork::client);
        registrar.playToServer(RollbackReq.TYPE, codec((b, p) -> revision(b, p, p.rev()),
                b -> new RollbackReq(b.readVarInt(), b.readVarInt())),
                (p, ctx) -> server(p, ctx, OpSyncNetwork::rollback));
    }

    private static <T extends Message> CustomPacketPayload.Type<T> payload(String id) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(CreationExpansion.MOD_ID, "sync/" + id));
    }

    private static <T> StreamCodec<FriendlyByteBuf, T> codec(BiConsumer<FriendlyByteBuf, T> write, Function<FriendlyByteBuf, T> read) {
        return codec(MAX_BYTES, write, read);
    }

    private static <T> StreamCodec<FriendlyByteBuf, T> codec(int limit, BiConsumer<FriendlyByteBuf, T> write,
                                                            Function<FriendlyByteBuf, T> read) {
        return StreamCodec.of((buf, value) -> {
            int start = buf.writerIndex();
            write.accept(buf, value);
            if (buf.writerIndex() - start > limit) throw new EncoderException("OP sync payload exceeds " + limit);
        }, buf -> {
            if (buf.readableBytes() > limit) throw new DecoderException("OP sync payload exceeds " + limit);
            return read.apply(buf);
        });
    }

    private static <T> void list(FriendlyByteBuf buf, List<T> items, BiConsumer<FriendlyByteBuf, T> write) {
        if (items.size() > MAX_ENTRIES) throw new EncoderException("Too many OP sync entries");
        buf.writeVarInt(items.size());
        for (T item : items) write.accept(buf, item);
    }

    private static <T> List<T> list(FriendlyByteBuf buf, Function<FriendlyByteBuf, T> read) {
        int size = buf.readVarInt();
        if (size < 0 || size > MAX_ENTRIES) throw new DecoderException("Invalid OP sync entry count");
        List<T> items = new ArrayList<>(size);
        for (int i = 0; i < size; i++) items.add(read.apply(buf));
        return items;
    }

    private static byte[] bytes(FriendlyByteBuf buf, int max) {
        int size = buf.readVarInt();
        if (size < 0 || size > max || size > buf.readableBytes()) throw new DecoderException("Invalid OP sync data size");
        byte[] data = new byte[size];
        buf.readBytes(data);
        return data;
    }

    private static void key(FriendlyByteBuf buf, Key key) {
        buf.writeEnum(key.root());
        buf.writeUtf(key.path(), OpSyncFiles.MAX_PATH);
    }

    private static Key key(FriendlyByteBuf buf) {
        int ordinal = buf.readVarInt();
        if (ordinal < 0 || ordinal >= Root.values().length) throw new DecoderException("Invalid OP sync root");
        return new Key(Root.values()[ordinal], buf.readUtf(OpSyncFiles.MAX_PATH));
    }

    private static void meta(FriendlyByteBuf buf, FileMeta meta) {
        key(buf, meta.key());
        buf.writeUtf(meta.sha256(), 64);
        buf.writeVarInt(meta.sizeBytes());
    }

    private static FileMeta meta(FriendlyByteBuf buf) {
        return new FileMeta(key(buf), buf.readUtf(64), buf.readVarInt());
    }

    private static void revision(FriendlyByteBuf buf, Message packet, int rev) {
        buf.writeVarInt(packet.id());
        buf.writeVarInt(rev);
    }

    static StreamCodec<FriendlyByteBuf, PushReq> pushCodec() {
        return codec(OpSyncTransfers.MAX_PACKET_BYTES, OpSyncNetwork::encodePush,
                buf -> new PushReq(buf.readVarInt(), buf.readBoolean(), buf.readUUID(), buf.readVarInt(), buf.readVarInt(),
                        list(buf, data -> new PushFragment(key(data), data.readBoolean() ? data.readUtf(64) : null,
                                data.readVarInt(), data.readVarInt(), bytes(data, OpSyncTransfers.MAX_PACKET_BYTES)))));
    }

    private static void encodePush(FriendlyByteBuf b, PushReq p) {
        b.writeVarInt(p.id());
        b.writeBoolean(p.force());
        b.writeUUID(p.transferId());
        b.writeVarInt(p.partIndex());
        b.writeVarInt(p.partCount());
        list(b, p.fragments(), (buf, fragment) -> {
            key(buf, fragment.key());
            buf.writeBoolean(fragment.expectedServerHash() != null);
            if (fragment.expectedServerHash() != null) buf.writeUtf(fragment.expectedServerHash(), 64);
            buf.writeVarInt(fragment.fileLength());
            buf.writeVarInt(fragment.offset());
            buf.writeByteArray(fragment.content());
        });
    }

    @FunctionalInterface
    private interface Action<T> {
        void run(ServerPlayer player, T packet) throws IOException;
    }

    private static <T extends Message> void server(T packet, IPayloadContext context, Action<T> action) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        context.enqueueWork(() -> {
            if (!player.hasPermissions(2)) {
                reply(player, packet, Outcome.error(0, "denied"));
                return;
            }
            try {
                action.run(player, packet);
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("OP sync {} failed for {}", packet.type().id(), player.getScoreboardName(), e);
                reply(player, packet, new Outcome(false, 0, "", List.of(String.valueOf(e.getMessage()))));
            }
        });
    }

    private static void client(Message packet, IPayloadContext context) {
        context.enqueueWork(() -> OpSyncClient.receive(packet));
    }

    private static void manifest(ServerPlayer player, ManifestReq req) throws IOException {
        int rev = OpSyncHistory.index().rev();
        var files = List.copyOf(MANIFEST_HASHES.scan(OpSyncFiles.gameRoot()).values());
        for (int start = 0; start < files.size(); start += MAX_ENTRIES) {
            int end = Math.min(start + MAX_ENTRIES, files.size());
            PacketDistributor.sendToPlayer(player, new ManifestResp(req.id(), rev, files.subList(start, end), end == files.size()));
        }
        if (files.isEmpty()) PacketDistributor.sendToPlayer(player, new ManifestResp(req.id(), rev, List.of(), true));
    }

    private static void pull(ServerPlayer player, PullReq req) throws IOException {
        int rev = OpSyncHistory.index().rev();
        if (rev != req.rev()) {
            reply(player, req, Outcome.error(rev, "remote_changed"));
            return;
        }
        // Each requested hash is checked against the manifest observed by this client.
        var files = new java.util.LinkedHashMap<Key, FileMeta>();
        for (var meta : req.files()) {
            if (files.putIfAbsent(meta.key(), meta) != null) throw new IOException("Duplicate pull file: " + meta.key());
        }
        var data = OpSyncFiles.snapshot(OpSyncFiles.gameRoot(), files);
        var packet = new ArrayList<Slice>();
        int packetBytes = 32;
        for (var file : data.entrySet()) {
            byte[] content = file.getValue();
            int start = 0;
            do {
                int end = Math.min(start + SLICE_BYTES, content.length);
                int bytes = end - start + file.getKey().path().length() * 3 + 20;
                if (packet.size() == MAX_ENTRIES || packetBytes + bytes > PULL_BYTES) {
                    PacketDistributor.sendToPlayer(player, new PullResp(req.id(), rev, List.copyOf(packet), false));
                    packet.clear();
                    packetBytes = 32;
                }
                packet.add(new Slice(file.getKey(), start, Arrays.copyOfRange(content, start, end)));
                packetBytes += bytes;
                start = end;
            } while (start < content.length);
        }
        PacketDistributor.sendToPlayer(player, new PullResp(req.id(), rev, packet, true));
    }

    private static void push(ServerPlayer player, PushReq req) throws IOException {
        List<PushChange> changes;
        try {
            changes = OpSyncTransfers.accept(player.getUUID(), req, System.nanoTime());
        } catch (IllegalArgumentException e) {
            reply(player, req, new Outcome(false, 0, "upload_invalid", List.of(e.getMessage())));
            return;
        }
        if (changes != null) {
            var result = OpSyncHistory.push(player.server, req.force(), changes, player.getGameProfile().getName());
            for (var change : changes) MANIFEST_HASHES.invalidate(OpSyncFiles.file(OpSyncFiles.gameRoot(), change.key()));
            reply(player, req, result);
        }
    }

    private static void rollback(ServerPlayer player, RollbackReq req) throws IOException {
        try {
            reply(player, req, OpSyncHistory.rollback(player.server, req.rev(), player.getGameProfile().getName()));
        } finally {
            clearManifestCache();
        }
    }

    static void clearManifestCache() {
        MANIFEST_HASHES.clear();
    }

    private static void log(ServerPlayer player, LogReq req) throws IOException {
        var history = OpSyncHistory.index();
        PacketDistributor.sendToPlayer(player, new LogResp(req.id(), history.rev(), history.history()));
    }

    private static void reply(ServerPlayer player, Message req, Outcome result) {
        var errors = result.errors().stream().limit(MAX_ENTRIES)
                .map(s -> s.substring(0, Math.min(s.length(), 2048))).toList();
        PacketDistributor.sendToPlayer(player, new PushResp(req.id(), result.ok(), result.rev(), result.code(), errors, result.errors().size() - errors.size()));
    }
}
