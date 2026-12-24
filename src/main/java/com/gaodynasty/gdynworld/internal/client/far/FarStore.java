package com.gaodynasty.gdynworld.internal.client.far;

import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/** 远景的磁盘部分：一个文件放 16×16 块，新内容往后追加，废掉的多了整理一次；每块带校验，坏了就当没有。只在远景线程里用。 */
final class FarStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAGIC = 0x4C464102, SLOTS = 256, HEADER = 4 + SLOTS * 12;

    private final class Region {
        final Path path;
        final RandomAccessFile file;
        final int[] at = new int[SLOTS], size = new int[SLOTS], crc = new int[SLOTS];
        long live = HEADER;

        Region(Path path) throws IOException {
            this.path = path;
            Files.createDirectories(path.getParent());
            file = new RandomAccessFile(path.toFile(), "rw");
            byte[] head = new byte[HEADER];
            var b = ByteBuffer.wrap(head);
            if (file.length() >= HEADER) {
                file.readFully(head);
                if (b.getInt() == MAGIC) {
                    for (int i = 0; i < SLOTS; i++) {
                        at[i] = b.getInt();
                        size[i] = b.getInt();
                        crc[i] = b.getInt();
                        if (size[i] < 0 || at[i] < 0 || (long) at[i] + size[i] > file.length()) size[i] = 0;
                        live += size[i];
                    }
                    return;
                }
                LOGGER.warn("Far terrain file {} is damaged, starting it over", path);
            }
            file.setLength(0);
            file.write(ByteBuffer.wrap(new byte[HEADER]).putInt(0, MAGIC).array());
        }

        byte @Nullable [] read(int slot) throws IOException {
            if (size[slot] == 0) return null;
            byte[] data = new byte[size[slot]];
            file.seek(at[slot]);
            file.readFully(data);
            var c = new CRC32();
            c.update(data);
            return (int) c.getValue() == crc[slot] ? data : null;
        }

        void write(int slot, byte[] data) throws IOException {
            long end = file.length();
            if (end > 2 * live + (1 << 18) || end + data.length > Integer.MAX_VALUE) end = compact();
            file.seek(end);
            file.write(data);   // 先写内容再改目录：中途断电，旧的那份还在
            var c = new CRC32();
            c.update(data);
            live += data.length - size[slot];
            at[slot] = (int) end;
            size[slot] = data.length;
            crc[slot] = (int) c.getValue();
            file.seek(4 + slot * 12L);
            file.write(ByteBuffer.allocate(12).putInt(at[slot]).putInt(size[slot]).putInt(crc[slot]).array());
        }

        private long compact() throws IOException {
            byte[][] all = new byte[SLOTS][];
            for (int i = 0; i < SLOTS; i++) all[i] = read(i);
            var out = ByteBuffer.allocate((int) live);
            out.putInt(MAGIC).position(HEADER);
            for (int i = 0; i < SLOTS; i++) {
                at[i] = out.position();
                size[i] = all[i] == null ? 0 : all[i].length;
                if (all[i] != null) out.put(all[i]);
            }
            live = out.position();
            for (int i = 0; i < SLOTS; i++) out.putInt(4 + i * 12, at[i]).putInt(8 + i * 12, size[i]).putInt(12 + i * 12, crc[i]);
            file.seek(0);   // 写一半断了，校验会把坏的那几块挡掉，下次路过再存
            file.write(out.array(), 0, (int) live);
            file.setLength(live);
            return live;
        }
    }

    /** 整个服务器或存档的，磁盘上限按它算。 */
    private final Path root;
    private final Path dir;
    private final Deflater deflater = new Deflater(3);
    private final Inflater inflater = new Inflater();
    private final LinkedHashMap<Path, Region> open = new LinkedHashMap<>(16, 0.75F, true);

    FarStore(Path root, String dimension) {
        this.root = root;
        dir = root.resolve(dimension);
    }

    private @Nullable Region region(int level, int x, int z, boolean create) throws IOException {
        Path p = dir.resolve(level + "/" + (x >> 4) + "." + (z >> 4) + ".far");
        Region r = open.get(p);
        if (r != null) return r;
        if (!create && !Files.exists(p)) return null;
        if (open.size() >= 24) {
            Iterator<Region> it = open.values().iterator();
            it.next().file.close();
            it.remove();
        }
        open.put(p, r = new Region(p));
        return r;
    }

    @Nullable
    FarTile load(long key) {
        int level = FarTile.level(key), x = FarTile.x(key), z = FarTile.z(key);
        try {
            Region r = region(level, x, z, false);
            byte[] packed = r == null ? null : r.read((z & 15) << 4 | x & 15);
            if (packed == null) return null;
            inflater.reset();
            inflater.setInput(packed, 4, packed.length - 4);
            int length = ByteBuffer.wrap(packed).getInt();
            if (length < FarTile.CELLS || length > FarTile.CELLS * (1 + 16 * FarTile.MAX_RUNS)) return null;
            byte[] data = new byte[length];
            if (inflater.inflate(data) != length) return null;
            return FarTile.read(level, x, z, data);
        } catch (Exception e) {
            LOGGER.warn("Far terrain tile {} {} {} is damaged, dropping it", level, x, z, e);
            return null;
        }
    }

    void save(FarTile t) {
        t.dirty = false;
        byte[] data = t.write(), out = new byte[data.length + 1024];
        deflater.reset();
        deflater.setInput(data);
        deflater.finish();
        int n = deflater.deflate(out, 4, out.length - 4);
        if (!deflater.finished()) return;
        ByteBuffer.wrap(out).putInt(data.length);
        try {
            region(t.level, t.x, t.z, true).write((t.z & 15) << 4 | t.x & 15, java.util.Arrays.copyOf(out, n + 4));
        } catch (IOException e) {
            LOGGER.warn("Cannot save far terrain", e);
        }
    }

    /** 超过上限就删最久没写过的文件，细的先删。返回现在占多少。 */
    long limit(long bytes) {
        record Old(Path path, long size, long age) {}
        List<Old> all = new ArrayList<>();
        long total = 0;
        try (var files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".far"))::iterator) {
                long size = Files.size(p);
                total += size;
                int level = p.getParent().getFileName().toString().charAt(0) - '0';
                all.add(new Old(p, size, Files.getLastModifiedTime(p).toMillis() + level * 30L * 86_400_000));
            }
            all.sort(Comparator.comparingLong(Old::age));
            for (Old o : all) {
                if (total <= bytes) break;
                if (open.containsKey(o.path)) continue;
                Files.deleteIfExists(o.path);
                total -= o.size;
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            if (Files.exists(root)) LOGGER.warn("Cannot check far terrain size", e);
        }
        return total;
    }

    void close() {
        for (Region r : open.values()) try {
            r.file.close();
        } catch (IOException e) {
            LOGGER.warn("Cannot close {}", r.path, e);
        }
        open.clear();
        deflater.end();
        inflater.end();
    }
}
