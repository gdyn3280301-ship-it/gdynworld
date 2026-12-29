package com.gaodynasty.gdynworld.internal.physics.builtin;

import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;


import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;

/** Ordered redo log for persistent body transfers. A normal level save only acknowledges its own side. */
final class TransferLog {
    private TransferLog() {}
    private static Path folder(ServerLevel level) {
        return level.getServer().getWorldPath(LevelResource.ROOT).resolve("lordera").resolve("body-transfers");
    }

    private static List<Path> records(ServerLevel level) {
        Path dir=folder(level);
        if (!Files.isDirectory(dir)) return List.of();
        try (var files=Files.list(dir)) {
            return files.filter(f->f.getFileName().toString().matches("[0-9]{19}\\.nbt")).sorted().toList();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    static boolean pending(ServerLevel level) { return !records(level).isEmpty(); }

    private static long number(Path file) {
        return Long.parseLong(file.getFileName().toString().substring(0,19));
    }

    static void commit(BodySaves source,BodySaves dest,ListTag bodies,List<CompoundTag> joints,ListTag riders) {
        if (bodies.isEmpty()) return;
        var level=source.world.level;
        var root=new CompoundTag();
        root.putString("from",level.dimension().location().toString());
        root.putString("to",dest.world.level.dimension().location().toString());
        root.put("bodies",bodies);
        root.put("riders",riders);
        ListTag list=new ListTag();
        list.addAll(joints);
        root.put("joints",list);
        var dir=folder(level);
        try {
            Files.createDirectories(dir);
            var pending=records(level);
            long latest=Math.max(source.applied,dest.applied);
            if (!pending.isEmpty()) latest=Math.max(latest,number(pending.getLast()));
            long sequence=Math.max(Math.addExact(latest,1),System.currentTimeMillis());
            var file=dir.resolve(String.format(Locale.ROOT,"%019d.nbt",sequence));
            var temp=Files.createTempFile(dir,"move-",".tmp");
            try {
                NbtIo.writeCompressed(root,temp);
                try (var channel=java.nio.channels.FileChannel.open(temp,StandardOpenOption.WRITE)) {
                    channel.force(true);
                }
                Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                try { Files.deleteIfExists(temp); } catch (IOException cleanup) { e.addSuppressed(cleanup); }
                throw e;
            }
            source.applied=dest.applied=sequence;
            source.pending.add(new Ack(file,true,riders));
            dest.pending.add(new Ack(file,false,riders));
            source.setDirty();
            dest.setDirty();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    record Ack(Path file,boolean from,ListTag riders) {
        // NeoForge serializes saved-data writes. Never mark a failed write as committed.
        void written() throws IOException {
            if (!Files.exists(file)) return;
            Path own=file.resolveSibling(file.getFileName()+(from?".from":".to"));
            Path other=file.resolveSibling(file.getFileName()+(from?".to":".from"));
            if (Files.exists(other)) {
                for (var t:riders) RiderReceipt.retain(file.getParent(),(CompoundTag)t);
                Files.deleteIfExists(file);
                Files.deleteIfExists(other);
                Files.deleteIfExists(own);
            } else if (!Files.exists(own)) Files.createFile(own);
        }
    }

    static void replay(BodySaves saves,CompoundTag state) {
        var level=saves.world.level;
        String dimension=level.dimension().location().toString();
        saves.applied=state.getLong("transferSequence");
        for (var file:records(level)) {
            try {
                CompoundTag record=NbtIo.readCompressed(file,NbtAccounter.unlimitedHeap());
                boolean from=dimension.equals(record.getString("from"));
                if (!from && !dimension.equals(record.getString("to"))) continue;
                var riders=record.getList("riders",Tag.TAG_COMPOUND);
                com.gaodynasty.gdynworld.internal.physics.seat.SeatRecovery.replay(riders);
                saves.pending.add(new Ack(file,from,riders));
                saves.setDirty();
                if (number(file)<=saves.applied) continue;
                var incoming=record.getList("bodies",Tag.TAG_COMPOUND);
                Set<UUID> ids=new HashSet<>();
                for (Tag raw:incoming) ids.add(((CompoundTag)raw).getUUID("id"));
                if (ids.isEmpty() || ids.size()!=incoming.size()) throw new IOException("Invalid transfer graph");
                var bodies=state.getList("bodies",Tag.TAG_COMPOUND);
                var joints=state.getList("joints",Tag.TAG_COMPOUND);
                bodies.removeIf(t->t instanceof CompoundTag b && b.hasUUID("id") && ids.contains(b.getUUID("id")));
                joints.removeIf(t->t instanceof CompoundTag j && (j.hasUUID("a") && ids.contains(j.getUUID("a"))
                        || j.hasUUID("b") && ids.contains(j.getUUID("b"))));
                if (!from) {
                    for (Tag raw:incoming) {
                        var body=(CompoundTag)raw;
                        for (Tag part:body.getList("pieces",Tag.TAG_COMPOUND)) ((CompoundTag)part).putInt("land",-1);
                        bodies.add(body);
                    }
                    joints.addAll(record.getList("joints",Tag.TAG_COMPOUND));
                }
                state.put("bodies",bodies);
                state.put("joints",joints);
                saves.applied=number(file);
            } catch (NoSuchFileException ignored) {
                // Both saved-data writes completed during the directory scan.
            } catch (IOException e) { throw new UncheckedIOException("Cannot replay "+file,e); }
        }
    }
}
