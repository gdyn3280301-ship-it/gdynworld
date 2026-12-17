package com.gaodynasty.lordera.creation.sync;

import com.gaodynasty.lordera.creation.CreationExpansion;
import com.gaodynasty.lordera.creation.sync.OpSyncFiles.Key;
import com.gaodynasty.lordera.creation.sync.OpSyncNetwork.PushChange;
import com.gaodynasty.lordera.creation.sync.OpSyncNetwork.PushFragment;
import com.gaodynasty.lordera.creation.sync.OpSyncNetwork.PushReq;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@EventBusSubscriber(modid = CreationExpansion.MOD_ID)
final class OpSyncTransfers {
    static long maxUploadBytes() { return OpSyncConfig.maxUploadBytes(); }
    static int maxUploadFiles() { return OpSyncConfig.maxUploadFiles(); }
    static final int MAX_PACKET_BYTES = 900 * 1024;
    private static int maxParts() { return OpSyncConfig.maxParts(); }
    private static final int MAX_ACTIVE = 4;
    private static long timeoutNanos() { return OpSyncConfig.transferTimeoutNanos(); }
    // Each player may own one in-flight transfer, identified by its transfer UUID.
    private static final HashMap<UUID, Incoming> ACTIVE = new HashMap<>();

    private OpSyncTransfers() {}

    static List<PushReq> split(int requestId, boolean force, List<PushChange> changes) {
        List<List<PushFragment>> parts = new ArrayList<>();
        List<PushFragment> part = new ArrayList<>();
        int available = MAX_PACKET_BYTES - 64; // Frame header and entry count.
        long totalBytes = 0;
        if (changes.isEmpty() || changes.size() > maxUploadFiles()) throw new IllegalArgumentException("Invalid upload file count");
        for (PushChange change : changes) {
            byte[] content = change.content();
            int length = content == null ? -1 : content.length;
            totalBytes += Math.max(0, length);
            if (length > OpSyncFiles.maxFile() || totalBytes > maxUploadBytes()) throw new IllegalArgumentException("Upload is too large");
            int overhead = 128 + change.key().path().length() * 3; // UTF-8 path, expected hash, offsets and lengths.
            int offset = 0;
            do {
                int remaining = Math.max(0, length) - offset;
                if (part.size() == OpSyncNetwork.MAX_ENTRIES || available < overhead + (remaining > 0 ? 1 : 0)) {
                    parts.add(part);
                    part = new ArrayList<>();
                    available = MAX_PACKET_BYTES - 64;
                }
                int size = Math.min(remaining, available - overhead);
                byte[] bytes = size == 0 ? new byte[0] : Arrays.copyOfRange(content, offset, offset + size);
                part.add(new PushFragment(change.key(), change.expectedServerHash(), length, offset, bytes));
                available -= overhead + size;
                offset += size;
            } while (offset < length);
        }
        parts.add(part);
        UUID transfer = UUID.randomUUID();
        List<PushReq> requests = new ArrayList<>(parts.size());
        for (int i = 0; i < parts.size(); i++) {
            requests.add(new PushReq(requestId, force, transfer, i, parts.size(), parts.get(i)));
        }
        return requests;
    }

    /**
     * Returns null until all parts arrive. Network handlers call this only on the server thread after checking OP.
     */
    @Nullable
    static List<PushChange> accept(UUID player, PushReq req, long now) {
        int count = req.partCount();
        int part = req.partIndex();
        if (count < 1 || count > maxParts() || part < 0 || part >= count || req.fragments().isEmpty()) {
            throw new IllegalArgumentException("Invalid upload part");
        }
        Incoming upload = ACTIVE.get(player);
        if (upload != null && now - upload.last >= timeoutNanos()) {
            ACTIVE.remove(player);
            upload = null;
        }
        if (upload == null) {
            if (part != 0 || ACTIVE.size() >= MAX_ACTIVE) throw new IllegalArgumentException("No available upload slot");
            upload = new Incoming(req, now);
            ACTIVE.put(player, upload);
        } else if (!upload.transfer.equals(req.transferId())) {
            throw new IllegalArgumentException("Another upload is in progress");
        }

        try {
            if (upload.next != part || upload.count != count || upload.id != req.id() || upload.force != req.force()) {
                throw new IllegalArgumentException("Inconsistent upload part");
            }
            for (PushFragment fragment : req.fragments()) upload.append(fragment);
            upload.next++;
            upload.last = now;
            if (upload.next < count) return null;
            if (upload.file != null) throw new IllegalArgumentException("Incomplete upload file");
            ACTIVE.remove(player);
            return upload.entries;
        } catch (IllegalArgumentException e) {
            ACTIVE.remove(player);
            throw e;
        }
    }

    private static final class Incoming {
        final UUID transfer;
        final int id;
        final boolean force;
        final int count;
        // 超时按最后一次收到分片算：分片按客户端收到确认才继续发，慢链路上整个传输可以超过超时时长
        long last;
        final List<PushChange> entries = new ArrayList<>();
        final HashSet<Key> seen = new HashSet<>();
        int next;
        long bytes;
        @Nullable PendingFile file;

        Incoming(PushReq req, long now) {
            transfer = req.transferId();
            id = req.id();
            force = req.force();
            count = req.partCount();
            last = now;
        }

        void append(PushFragment fragment) {
            int length = fragment.fileLength();
            int offset = fragment.offset();
            int size = fragment.content().length;
            if (length < -1 || length > OpSyncFiles.maxFile() || offset < 0
                    || offset > Math.max(0, length) || size > Math.max(0, length) - offset
                    || (length > 0 && size == 0)) {
                throw new IllegalArgumentException("Invalid upload file range: " + fragment.key());
            }
            if (file == null) {
                if (offset != 0 || !seen.add(fragment.key()) || seen.size() > maxUploadFiles()
                        || bytes + Math.max(0, length) > maxUploadBytes()) {
                    throw new IllegalArgumentException("Duplicate file or upload limit exceeded: " + fragment.key());
                }
                if (length == -1) {
                    entries.add(new PushChange(fragment.key(), fragment.expectedServerHash(), null));
                    return;
                }
                bytes += length;
                file = new PendingFile(fragment.key(), fragment.expectedServerHash(), new byte[length]);
            }
            if (offset != file.offset || length != file.content.length || !file.key.equals(fragment.key())
                    || !Objects.equals(file.expectedHash, fragment.expectedServerHash())) {
                throw new IllegalArgumentException("Inconsistent upload file: " + fragment.key());
            }
            System.arraycopy(fragment.content(), 0, file.content, offset, size);
            file.offset += size;
            if (file.offset == length) {
                entries.add(new PushChange(file.key, file.expectedHash, file.content));
                file = null;
            }
        }
    }

    private static final class PendingFile {
        final Key key;
        @Nullable final String expectedHash;
        final byte[] content;
        int offset;

        PendingFile(Key key, @Nullable String expectedHash, byte[] content) {
            this.key = key;
            this.expectedHash = expectedHash;
            this.content = content;
        }
    }

    /** 丢掉这个玩家正在收的上传（例如中途发现没有权限）。 */
    static void abort(UUID player) {
        ACTIVE.remove(player);
    }

    static List<UUID> expire(long now) {
        var expired = new ArrayList<UUID>();
        ACTIVE.forEach((id, upload) -> {
            if (now - upload.last >= timeoutNanos()) expired.add(id);
        });
        expired.forEach(ACTIVE::remove);
        return expired;
    }

    @SubscribeEvent
    static void onTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        for (UUID id : expire(System.nanoTime())) {
            var player = event.getServer().getPlayerList().getPlayer(id);
            if (player != null) OpSyncNetwork.interrupted(player);
        }
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && ACTIVE.remove(player.getUUID()) != null) {
            OpSyncNetwork.interrupted(player);
        }
    }

    @SubscribeEvent
    static void onStop(ServerStoppedEvent event) {
        ACTIVE.clear();
        OpSyncNetwork.clearManifestCache();
    }
}
