package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.gdynworld.api.script.ScriptImport.Root;
import com.gaodynasty.gdynworld.internal.pack.Packs;
import com.gaodynasty.gdynworld.internal.script.ScriptRuntime;
import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.FileMeta;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.gaodynasty.lordera.creation.sync.OpSyncHistory.Outcome;
import com.gaodynasty.lordera.creation.sync.OpSyncHistory.Version;
import com.mojang.logging.LogUtils;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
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
    // 清单扫描和拉取读盘不占服务端主线程；单线程按请求顺序执行
    private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lordera-opsync-io");
        t.setDaemon(true);
        return t;
    });

    /**
     * 请求 ID 的这一位标记「按包上传」（{@code sync upload}）：清单带上包里的多段语言键，推送不改道到 local，
     * 包所有者（非 OP）也能用，只能看到、改动自己能改的包。旧客户端的 ID 从 1 递增，碰不到这一位，协议不变。
     */
    static final int UPLOAD = 1 << 30;

    static boolean upload(int id) {
        return (id & UPLOAD) != 0;
    }

    /**
     * 文件键的第一段是包 ID（{@code 包ID/相对路径}）；没写包的落在 {@code local}，和 {@link OpSyncFiles#file} 一致，
     * 不然查权限的包和真正读写的包对不上。键里不可能有 {@code ..}、盘符、反斜杠，{@link OpSyncFiles.Key} 建的时候就拒绝。
     */
    static String packOf(Key key) {
        String path = key.path();
        int slash = path.indexOf('/');
        return slash > 0 ? path.substring(0, slash) : Packs.LOCAL;
    }

    /** 要的文件是不是全在能动的包里。空的不算。 */
    static boolean within(List<FileMeta> files, java.util.function.Predicate<String> editable) {
        return !files.isEmpty() && files.stream().allMatch(m -> editable.test(packOf(m.key())));
    }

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

    /** 服务端收到第 {@code nextPart - 1} 片后回执，客户端据此推进发送窗口。最后一片的回执是 {@link PushResp}。 */
    record PushAck(int id, UUID transferId, int nextPart) implements Message {
        static final Type<PushAck> TYPE = payload("push_ack");
        @Override public Type<PushAck> type() { return TYPE; }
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

    record ResultReq(int id, UUID transaction, String digest) implements Message {
        static final Type<ResultReq> TYPE = payload("result_req");
        @Override public Type<ResultReq> type() { return TYPE; }
    }

    public static void recoverBeforePrewarm() {
        try {
            new OpSyncJournal(OpSyncFiles.gameRoot()).recover();
        } catch (IOException e) {
            throw new IllegalStateException("OP sync recovery blocked. Preserve .op_sync_history and inspect the journal", e);
        }
    }

    record RollbackReq(int id, int rev, UUID transaction) implements Message {
        static final Type<RollbackReq> TYPE = payload("rollback_req");
        @Override public Type<RollbackReq> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("5");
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
        registrar.playToClient(PushAck.TYPE, codec((b, p) -> {
            b.writeVarInt(p.id());
            b.writeUUID(p.transferId());
            b.writeVarInt(p.nextPart());
        }, b -> new PushAck(b.readVarInt(), b.readUUID(), b.readVarInt())), OpSyncNetwork::client);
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
                buf.writeUtf(v.shortVersion(), 10);
            });
        }, b -> new LogResp(b.readVarInt(), b.readVarInt(), list(b, buf -> new Version(
                buf.readVarInt(), buf.readLong(), buf.readUtf(64), buf.readVarInt(), buf.readUtf(16), buf.readUtf(10))))), OpSyncNetwork::client);
        registrar.playToServer(ResultReq.TYPE, codec((b, p) -> {
            b.writeVarInt(p.id());
            b.writeUUID(p.transaction());
            b.writeUtf(p.digest(), 64);
        }, b -> new ResultReq(b.readVarInt(), b.readUUID(), b.readUtf(64))),
                (p, ctx) -> server(p, ctx, (player, request) -> {
                    var result = new OpSyncJournal(OpSyncFiles.gameRoot()).lookup(player.getUUID(),
                            request.transaction(), request.digest());
                    reply(player, request, result == null ? Outcome.error(0, "tx_missing") : result);
                }));
        registrar.playToServer(RollbackReq.TYPE, codec((b, p) -> {
            revision(b, p, p.rev());
            b.writeUUID(p.transaction());
        }, b -> new RollbackReq(b.readVarInt(), b.readVarInt(), b.readUUID())),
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
            if (!permitted(player, packet)) {
                reply(player, packet, Outcome.error(0, "denied"));
                return;
            }
            try {
                action.run(player, packet);
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("OP sync {} failed for {}", packet.type().id(), player.getScoreboardName(), e);
                reply(player, packet, new Outcome(false, 0, "uncertain", List.of(String.valueOf(e.getMessage()))));
            }
        });
    }

    /**
     * OP（二级）什么都能做。包所有者只能动自己能改的包：要清单（只列这些包）、读这些包的文件、
     * 推送（逐片按包查 {@code Packs.mayEdit}），以及查自己发起的事务结果。
     */
    private static boolean permitted(ServerPlayer player, Message packet) {
        if (player.hasPermissions(2)) return true;
        return switch (packet) {
            case ResultReq request -> true;
            case ManifestReq request -> upload(request.id()) && !Packs.ownedBy(player.getUUID()).isEmpty();
            case PushReq request -> upload(request.id());
            case PullReq request -> upload(request.id()) && within(request.files(), id -> Packs.mayEdit(player, id));
            default -> false;
        };
    }

    private static void client(Message packet, IPayloadContext context) {
        context.enqueueWork(() -> OpSyncClient.receive(packet));
    }

    @FunctionalInterface
    private interface IoWork<T> {
        T run() throws IOException;
    }

    /** 在后台线程跑 {@code work}，结果回服务端主线程交给 {@code then}；玩家已离线或失去 OP 时丢弃。 */
    private static <T> void background(ServerPlayer player, Message req, IoWork<T> work, Action<T> then) {
        var server = player.server;
        IO.execute(() -> {
            T result = null;
            Exception failure = null;
            try {
                result = work.run();
            } catch (IOException | RuntimeException e) {
                failure = e;
            }
            T done = result;
            Exception error = failure;
            server.execute(() -> {
                if (server.getPlayerList().getPlayer(player.getUUID()) != player) return;
                if (!permitted(player, req)) {
                    reply(player, req, Outcome.error(0, "denied"));
                    return;
                }
                try {
                    if (error != null) throw error;
                    then.run(player, done);
                } catch (Exception e) {
                    LogUtils.getLogger().warn("OP sync {} failed for {}", req.type().id(), player.getScoreboardName(), e);
                    reply(player, req, new Outcome(false, 0, "uncertain", List.of(String.valueOf(e.getMessage()))));
                }
            });
        });
    }

    private static void manifest(ServerPlayer player, ManifestReq req) throws IOException {
        int rev = OpSyncHistory.index().rev();
        var root = OpSyncFiles.gameRoot();
        boolean upload = upload(req.id());
        // 非 OP 只看自己能改的包；所有者表在主线程取一份
        java.util.Set<String> editable = player.hasPermissions(2) ? null : java.util.Set.copyOf(Packs.ownedBy(player.getUUID()));
        background(player, req, () -> MANIFEST_HASHES.scan(root).values().stream()
                // 兼容 0.3.4 旧客户端：旧客户端 Key 校验禁止 LANG 路径包含斜杠，ManifestResp 先过滤多段 LANG 键。
                // 按包上传的新客户端要包里的语言文件哈希，不过滤
                .filter(m -> upload || m.key().root() != Root.LANG || !m.key().path().contains("/"))
                .filter(m -> editable == null || editable.contains(packOf(m.key())))
                .toList(), (target, files) -> {
            // 扫描期间有人提交了新版本：重扫，保证清单和版本号一致
            if (OpSyncHistory.index().rev() != rev) {
                manifest(target, req);
                return;
            }
            for (int start = 0; start < files.size(); start += MAX_ENTRIES) {
                int end = Math.min(start + MAX_ENTRIES, files.size());
                PacketDistributor.sendToPlayer(target, new ManifestResp(req.id(), rev, files.subList(start, end), end == files.size()));
            }
            if (files.isEmpty()) PacketDistributor.sendToPlayer(target, new ManifestResp(req.id(), rev, List.of(), true));
        });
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
        var root = OpSyncFiles.gameRoot();
        background(player, req, () -> slices(req, rev, OpSyncFiles.snapshot(root, files)), (target, packets) -> {
            int now = OpSyncHistory.index().rev();
            if (now != rev) {
                reply(target, req, Outcome.error(now, "remote_changed"));
                return;
            }
            for (var packet : packets) PacketDistributor.sendToPlayer(target, packet);
        });
    }

    private static List<PullResp> slices(PullReq req, int rev, java.util.Map<Key, byte[]> data) {
        var packets = new ArrayList<PullResp>();
        var packet = new ArrayList<Slice>();
        int packetBytes = 32;
        for (var file : data.entrySet()) {
            byte[] content = file.getValue();
            int start = 0;
            do {
                int end = Math.min(start + SLICE_BYTES, content.length);
                int bytes = end - start + file.getKey().path().length() * 3 + 20;
                if (packet.size() == MAX_ENTRIES || packetBytes + bytes > PULL_BYTES) {
                    packets.add(new PullResp(req.id(), rev, List.copyOf(packet), false));
                    packet.clear();
                    packetBytes = 32;
                }
                packet.add(new Slice(file.getKey(), start, Arrays.copyOfRange(content, start, end)));
                packetBytes += bytes;
                start = end;
            } while (start < content.length);
        }
        packets.add(new PullResp(req.id(), rev, List.copyOf(packet), true));
        return packets;
    }

    private static void push(ServerPlayer player, PushReq req) throws IOException {
        boolean upload = upload(req.id());
        if (!player.hasPermissions(2)) {
            for (var fragment : req.fragments()) {
                if (!Packs.mayEdit(player, packOf(fragment.key()))) {
                    OpSyncTransfers.abort(player.getUUID());
                    reply(player, req, new Outcome(false, 0, "denied", List.of(packOf(fragment.key()))));
                    return;
                }
            }
        }
        List<PushChange> changes;
        try {
            changes = OpSyncTransfers.accept(player.getUUID(), req, System.nanoTime());
        } catch (IllegalArgumentException e) {
            announce(player, "invalid", ChatFormatting.RED, false, player.getScoreboardName());
            reply(player, req, new Outcome(false, 0, "upload_invalid", List.of(e.getMessage())));
            return;
        }
        String author = player.getGameProfile().getName();
        if (changes == null) {
            int received = req.partIndex() + 1;
            int step = Math.max(1, (req.partCount() + 9) / 10);
            if (received == 1 || received % step == 0) {
                announce(player, "receiving", ChatFormatting.AQUA, true, author, received, req.partCount());
            }
            PacketDistributor.sendToPlayer(player, new PushAck(req.id(), req.transferId(), received));
            return;
        }
        if (upload) {
            // 按包上传只写已有的文件夹包，不改道到 local
            var missing = new java.util.TreeSet<String>();
            for (var change : changes) {
                var pack = Packs.get(packOf(change.key()));
                if (pack == null || pack.zipped()) missing.add(packOf(change.key()));
            }
            if (!missing.isEmpty()) {
                reply(player, req, new Outcome(false, OpSyncHistory.index().rev(), "pack_missing", List.copyOf(missing)));
                return;
            }
        }
        var tx = OpSyncJournal.push(player.getUUID(), req.transferId(), req.force(), changes);
        if (answered(player, req, tx)) return;
        announce(player, "start", ChatFormatting.YELLOW, false, author, changes.size());
        var server=player.server;
        var scripts=changes.stream().filter(c->c.key().root()==Root.SCRIPTS)
                .map(c->new com.gaodynasty.gdynworld.api.script.ScriptImport.Entry(Root.SCRIPTS,c.key().path(),c.content())).toList();
        if (scripts.isEmpty()) {
            commitPush(player,req,changes,author,tx);
            return;
        }
        com.gaodynasty.gdynworld.api.script.ScriptImport.prepare(server,scripts,()->{
            if (server.getPlayerList().getPlayer(player.getUUID())!=player) return;
            if (!permitted(player,req)) { reply(player,req,Outcome.error(0,"denied")); return; }
            try {
                if (!answered(player,req,tx)) commitPush(player,req,changes,author,tx);
            } catch (IOException | RuntimeException e) {
                LogUtils.getLogger().warn("Failed to commit prepared scripts",e);
                reply(player,req,Outcome.error(0,"uncertain"));
            }
        });
    }

    private static void commitPush(ServerPlayer player,PushReq req,List<PushChange> changes,String author,OpSyncJournal.Tx tx) throws IOException {
        Outcome result = published(player, () -> OpSyncHistory.push(player.server, changes, author, tx, !upload(req.id())));
        for (var change : changes) MANIFEST_HASHES.invalidate(OpSyncFiles.file(OpSyncFiles.gameRoot(), change.key()));
        if (result.ok()) {
            result = withPushReport(changes, result);
        }
        reply(player, req, result);
    }

    /** 推完后收集本次涉及包的脚本编译数/报错和被跳过素材，附在 PushResp 里回给发起人。 */
    private static Outcome withPushReport(List<PushChange> changes, Outcome result) {
        var packs = new java.util.LinkedHashSet<String>();
        var skipped = new ArrayList<String>();
        for (var change : changes) {
            packs.add(packOf(change.key()));
            if (change.key().root() == Root.ASSETS && change.content() != null) {
                String rel = change.key().path().replace('\\', '/').toLowerCase(java.util.Locale.ROOT);
                byte[] data = change.content();
                int limit = com.gaodynasty.gdynworld.internal.asset.AssetSync.limit(rel);
                if (!net.minecraft.resources.ResourceLocation.isValidPath(rel)) {
                    skipped.add(rel + ": 非法文件名（仅允许小写字母、数字、_ - / .）");
                } else if (data.length > limit) {
                    skipped.add(rel + ": 超过上限 " + (limit / (1024 * 1024)) + " MB");
                } else if (rel.endsWith(".png") && !com.gaodynasty.gdynworld.internal.asset.AssetSync.validPng(data)) {
                    skipped.add(rel + ": PNG 格式无效或尺寸超过 2048×2048");
                }
            }
        }
        int loadedScripts = 0;
        for (var id : ScriptRuntime.types().keySet()) {
            int colon = id.indexOf(':');
            if (colon > 0 && packs.contains(id.substring(0, colon))) loadedScripts++;
        }
        var scriptErrors = new ArrayList<String>();
        var root = Packs.globalRoot().toAbsolutePath().normalize();
        for (var entry : ScriptRuntime.errors().entrySet()) {
            var p = entry.getKey().toAbsolutePath().normalize();
            String rel = p.startsWith(root) ? root.relativize(p).toString().replace('\\', '/') : p.getFileName().toString();
            boolean relevant = packs.isEmpty();
            for (String pack : packs) {
                if (rel.startsWith(pack + "/")) {
                    relevant = true;
                    break;
                }
            }
            if (!relevant) continue;
            for (String msg : entry.getValue()) {
                scriptErrors.add(rel + ": " + msg);
            }
        }
        var report = new ArrayList<String>();
        report.add("SUMMARY|" + loadedScripts + "|" + scriptErrors.size() + "|" + skipped.size());
        for (String err : scriptErrors) report.add("ERR|" + err);
        for (String sk : skipped) report.add("SKIP|" + sk);
        return new Outcome(true, result.rev(), result.code(), report);
    }

    private static boolean answered(ServerPlayer player, Message request, OpSyncJournal.Tx tx) throws IOException {
        var journal = new OpSyncJournal(OpSyncFiles.gameRoot());
        journal.requireClean();
        Outcome prior = journal.lookup(tx.actor(), tx.id(), tx.digest());
        if (prior == null) return false;
        reply(player, request, prior);
        return true;
    }

    private static void rollback(ServerPlayer player, RollbackReq req) throws IOException {
        var tx = OpSyncJournal.rollback(player.getUUID(), req.transaction(), req.rev());
        if (answered(player, req, tx)) return;
        try {
            String author = player.getGameProfile().getName();
            announce(player, "rollback", ChatFormatting.YELLOW, false, author, req.rev());
            reply(player, req, published(player, () -> OpSyncHistory.rollback(player.server, req.rev(), author, tx)));
        } finally {
            clearManifestCache();
        }
    }

    @FunctionalInterface
    private interface Publication {
        Outcome run() throws IOException;
    }

    private static Outcome published(ServerPlayer player, Publication publication) throws IOException {
        long start = System.nanoTime();
        Outcome result;
        try {
            result = publication.run();
        } catch (IOException | RuntimeException e) {
            announce(player, "failed", ChatFormatting.RED, false, player.getScoreboardName());
            throw e;
        }
        if (result.ok()) {
            int errors = ScriptRuntime.errors().size();
            announce(player, "done", errors == 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW, false,
                    result.rev(), ScriptRuntime.types().size(), errors, (System.nanoTime() - start) / 1_000_000);
            if (!result.errors().isEmpty()) {
                com.gaodynasty.gdynworld.api.script.DevReports.notifyObserversDetails(player, result.errors());
            }
        } else {
            announce(player, "conflict".equals(result.code()) ? "conflict" : "failed",
                    ChatFormatting.RED, false, player.getScoreboardName());
            if (!result.errors().isEmpty()) {
                com.gaodynasty.gdynworld.api.script.DevReports.notifyObserversDetails(player, result.errors());
            }
        }
        return result;
    }

    static void interrupted(ServerPlayer player) {
        announce(player, "interrupted", ChatFormatting.RED, false, player.getScoreboardName());
    }

    private static void announce(ServerPlayer player, String key, ChatFormatting color, boolean overlay, Object... args) {
        var message = Component.translatable("sync.lordera_creation.broadcast." + key, args).withStyle(color);
        com.gaodynasty.gdynworld.api.script.DevReports.send(player, message, overlay);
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
