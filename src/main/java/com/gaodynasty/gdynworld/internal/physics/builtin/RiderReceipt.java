package com.gaodynasty.gdynworld.internal.physics.builtin;

import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;

/** Retire a large body journal without assuming that vanilla player data was already saved. */
public final class RiderReceipt {
    private RiderReceipt() {}
    private static Path path(ServerPlayer player) {
        return player.serverLevel().getServer().getWorldPath(LevelResource.ROOT)
                .resolve("lordera/body-transfers").resolve(player.getUUID()+".seat");
    }

    private static CompoundTag read(Path file,UUID who) throws IOException {
        if (!Files.isRegularFile(file)) return null;
        var tag=NbtIo.readCompressed(file,NbtAccounter.create(65536));
        if (!tag.hasUUID("player") || !who.equals(tag.getUUID("player")) || !tag.hasUUID("body"))
            throw new IOException("Invalid seat receipt");
        return tag;
    }

    static synchronized void retain(Path dir,CompoundTag tag) throws IOException {
        UUID id=tag.getUUID("player");
        Path file=dir.resolve(id+".seat");
        var old=read(file,id);
        if (old!=null && old.getLong("revision")>=tag.getLong("revision")) return;
        Path tmp=Files.createTempFile(dir,"seat-",".tmp");
        try {
            NbtIo.writeCompressed(tag,tmp);
            try (var channel=java.nio.channels.FileChannel.open(tmp,StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }

    public static synchronized CompoundTag load(ServerPlayer p) {
        try { return read(path(p),p.getUUID()); }
        catch (IOException | RuntimeException error) {
            com.mojang.logging.LogUtils.getLogger().warn("Cannot read seat for {}",p.getUUID(),error);
            return null;
        }
    }

    public static synchronized void saved(ServerPlayer p,long revision) {
        var tag=load(p);
        if (tag==null || tag.getLong("revision")>revision) return;
        try { Files.deleteIfExists(path(p)); }
        catch (IOException error) {
            com.mojang.logging.LogUtils.getLogger().warn("Keeping seat receipt for {}",p.getUUID(),error);
        }
    }
}
