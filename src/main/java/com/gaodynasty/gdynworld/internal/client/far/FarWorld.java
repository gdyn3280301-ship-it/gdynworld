package com.gaodynasty.gdynworld.internal.client.far;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import com.gaodynasty.gdynworld.internal.far.FarData;
import com.gaodynasty.gdynworld.internal.far.FarNet;
import com.gaodynasty.gdynworld.internal.far.FarServer;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 一个维度的远景数据：自己一条线程，收区块、逐级合并、存盘、建网格都在上面，主线程只交拷贝、取网格。
 */
final class FarWorld implements Runnable {
    private static final int CACHE = 256;
    private static final long REDUCE_AFTER = 1_500_000_000L, FLUSH_EVERY = 20_000_000_000L;

    final ClientLevel level;
    final FarBlocks blocks = new FarBlocks();
    /** 主线程要的网格 → 急不急（小的先做）。 */
    final Map<Long, Double> wanted = new ConcurrentHashMap<>();
    final Queue<FarMesh> built = new ConcurrentLinkedQueue<>();
    /** 数据变了的块。 */
    final Queue<Long> changed = new ConcurrentLinkedQueue<>();
    final AtomicLong captured = new AtomicLong(), meshed = new AtomicLong(), busyNanos = new AtomicLong();
    volatile long diskBytes;
    private final Queue<FarCapture> captures = new ConcurrentLinkedQueue<>();
    private final ArrayDeque<FarCapture> later = new ArrayDeque<>();
    private final int minY;
    private final long limit;
    private final FarStore store;
    private final Thread thread;
    private final LinkedHashMap<Long, FarTile> tiles = new LinkedHashMap<>(64, 0.75F, true);
    private final LongOpenHashSet absent = new LongOpenHashSet();
    /** 等着把自己合并进上一级的块 → 什么时候变的。 */
    private final Long2LongOpenHashMap reduce = new Long2LongOpenHashMap();
    private volatile boolean closed;

    FarWorld(ClientLevel level, Path root, String dimension, long limit) {
        this.level = level;
        this.limit = limit;
        minY = level.getMinBuildHeight();
        store = new FarStore(root, dimension);
        thread = new Thread(this, "Lordera far terrain");
        thread.setPriority(Thread.MIN_PRIORITY + 1);
        thread.setDaemon(false);   // 退出时要把最后一批写完
        thread.start();
    }

    void capture(FarCapture c) {
        captures.add(c);
        wake();
    }

    int backlog() {
        return captures.size();
    }

    void wake() {
        synchronized (captures) {
            captures.notify();
        }
    }

    void close(boolean wait) {
        closed = true;
        wake();
        if (wait) try {
            thread.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void run() {
        long flushed = System.nanoTime();
        try {
            diskBytes = store.limit(limit);
            while (!closed) {
                long start = System.nanoTime();
                boolean did = false;
                for (int i = 0; i < 4; i++) did |= captureOne();
                did |= receiveOne();
                did |= scout();
                did |= reduceOne(start - REDUCE_AFTER);
                did |= meshOne();
                if (start - flushed > FLUSH_EVERY) {
                    flushed = start;
                    boolean any = false;
                    for (FarTile t : tiles.values()) if (t.dirty) {
                        any = true;
                        store.save(t);
                    }
                    if (any) diskBytes = store.limit(limit);
                }
                if (did) busyNanos.addAndGet(System.nanoTime() - start);
                else synchronized (captures) {
                    if (!closed && captures.isEmpty()) captures.wait(100);
                }
            }
            while (captureOne()) ;
            while (receiveOne()) ;
            while (reduceOne(Long.MAX_VALUE)) ;
            for (FarTile t : tiles.values()) if (t.dirty) store.save(t);
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            LogUtils.getLogger().error("Far terrain stopped", t);
        } finally {
            store.close();
        }
    }

    private boolean captureOne() {
        FarCapture c = captures.poll();
        if (c == null) {
            c = closed ? null : later.poll();
            if (c == null) return false;
        }
        int[][] columns = c.columns(blocks);
        if (columns == null) {   // 有没见过的方块，主线程下一刻算好颜色再来
            if (!closed) later.add(c);
            return false;
        }
        long key = FarTile.key(0, c.chunkX >> 2, c.chunkZ >> 2);
        FarTile t = tile(key, true);
        int ox = (c.chunkX & 3) << 4, oz = (c.chunkZ & 3) << 4;
        boolean any = false;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) any |= t.set(ox + x, oz + z, columns[z << 4 | x]);
        captured.incrementAndGet();
        if (any) touched(t);
        return true;
    }

    // ---- 没去过的地方：向服务端要 ----

    /** 主线程每刻告诉这里镜头在哪、看多远、原版自己画到哪。 */
    volatile double eyeX, eyeZ;
    volatile int reach, view;
    /** 要发出去的请求，主线程发。 */
    final Queue<FarNet.Ask> asks = new ConcurrentLinkedQueue<>();
    private final Queue<FarNet.Reply> replies = new ConcurrentLinkedQueue<>();
    private final Queue<Painted> painting = new ArrayDeque<>();
    private final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap out = new Long2LongOpenHashMap();
    /** 已经齐了的，或者服务端说给不了的（值是什么时候再问）。 */
    private final Long2LongOpenHashMap settled = new Long2LongOpenHashMap();
    private int scoutX = Integer.MIN_VALUE, scoutZ, scoutAt, scoutLevel = 3;
    final AtomicLong received = new AtomicLong();

    private record Painted(FarNet.Reply reply, FarData data) {}

    void receive(FarNet.Reply r) {
        replies.add(r);
        wake();
    }

    private boolean receiveOne() {
        Painted p = null;
        FarNet.Reply r = replies.poll();
        if (r != null) {
            long key = FarTile.key(r.level(), r.x(), r.z());
            if (r.kind() != FarNet.CHANGED) out.remove(key);
            if (r.kind() == FarNet.REFUSED) {
                settled.put(key, System.nanoTime() + 60_000_000_000L);
                return true;
            }
            FarData d = r.level() == 0 || r.level() == 3 ? FarData.read(r.data()) : null;
            if (d == null) return true;
            p = new Painted(r, d);
        } else if (!closed) p = painting.poll();
        if (p == null) return false;
        if (!paint(p)) {   // 有没见过的方块
            painting.add(p);
            return r != null;
        }
        received.incrementAndGet();
        return true;
    }

    private boolean paint(Painted p) {
        var r = p.reply;
        var biomes = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
        var paint = new FarPaint(blocks, minY, level.getHeight());
        int[][] cells = new int[FarTile.CELLS][];
        boolean unknown = false;
        int cell = 1 << r.level();
        for (int i = 0; i < cells.length; i++) if (p.data.cells[i] != null) {
            var biome = biomes.byId(p.data.biomes[i]);
            if (biome == null) return true;   // 对不上就当没收到
            cells[i] = paint.column(p.data.cells[i], (r.x() * FarTile.SIZE + i % FarTile.SIZE) * cell, (r.z() * FarTile.SIZE + i / FarTile.SIZE) * cell, y -> biome);
            unknown |= cells[i] == null;
        }
        if (unknown) return false;
        FarTile t = tile(FarTile.key(r.level(), r.x(), r.z()), true);
        boolean any = false;
        for (int i = 0; i < cells.length; i++) if (cells[i] != null && (t.cells[i] == null || r.kind() == FarNet.CHANGED)) any |= t.set(i % FarTile.SIZE, i / FarTile.SIZE, cells[i]);
        if (any) touched(t);
        return true;
    }

    /** 从近到远一圈圈找缺的：先把粗的铺满，再补细的。每次只看几块，不占住线程。 */
    private boolean scout() {
        if (reach == 0 || out.size() >= FarServer.PER_PLAYER - 2 || !painting.isEmpty()) return false;
        long now = System.nanoTime();
        int cx = Math.floorDiv((int) Math.floor(eyeX), 64), cz = Math.floorDiv((int) Math.floor(eyeZ), 64);
        if (Math.max(Math.abs(cx - scoutX), Math.abs(cz - scoutZ)) > 1) {   // 走远了，从头找
            scoutX = cx;
            scoutZ = cz;
            scoutAt = 0;
            scoutLevel = 3;
        }
        out.values().removeIf(t -> now - t > 60_000_000_000L);   // 回信丢了
        for (int tries = 0; tries < 24; tries++) {
            int size = 64 << scoutLevel, ring = reach / size + 1, side = ring * 2 + 1;
            if (scoutAt >= side * side) {
                if (scoutLevel == 0) return false;
                scoutLevel = 0;
                scoutAt = 0;
                continue;
            }
            long at = spiral(scoutAt++);
            int x = Math.floorDiv(scoutX * 64, size) + (int) (at >> 32), z = Math.floorDiv(scoutZ * 64, size) + (int) at;
            double dx = (x + 0.5) * size - eyeX, dz = (z + 0.5) * size - eyeZ;
            if (Math.max(Math.abs(dx), Math.abs(dz)) - size / 2.0 > reach) continue;
            long key = FarTile.key(scoutLevel, x, z);
            if (out.containsKey(key) || settled.get(key) > now) continue;
            int mask = missing(key);
            if (scoutLevel == 0) for (int i = 0; i < 16; i++) {   // 原版马上会画的不要，自己会拍
                double bx = ((x << 2) + (i & 3)) * 16 + 8 - eyeX, bz = ((z << 2) + (i >> 2)) * 16 + 8 - eyeZ;
                if (Math.max(Math.abs(bx), Math.abs(bz)) < view * 16 - 16) mask &= ~(1 << i);
            }
            if (mask == 0) {
                if (scoutLevel == 3 || missing(key) == 0) settled.put(key, Long.MAX_VALUE);
                continue;
            }
            out.put(key, now);
            asks.add(new FarNet.Ask(level.dimension().location(), scoutLevel, x, z, mask));
            return true;
        }
        return true;
    }

    /** 缺哪几个区块；粗的只看整块缺不缺。不进缓存，免得把正用着的挤出去。 */
    private int missing(long key) {
        FarTile t = tiles.get(key);
        if (t == null && !absent.contains(key)) t = store.load(key);
        if (t == null) return 0xFFFF;
        return FarTile.level(key) == 0 ? t.missing() : t.full() == 15 ? 0 : 0xFFFF;
    }

    /** 第 n 个：从中心往外一圈圈绕。 */
    private static long spiral(int n) {
        if (n == 0) return 0;
        int r = (int) Math.ceil((Math.sqrt(n + 1) - 1) / 2), side = r * 2, i = n - (side - 1) * (side - 1), x, z;
        switch (i / side) {
            case 0 -> { x = -r + i; z = -r; }
            case 1 -> { x = r; z = -r + i - side; }
            case 2 -> { x = r - (i - 2 * side); z = r; }
            default -> { x = -r; z = r - (i - 3 * side); }
        }
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    private void touched(FarTile t) {
        changed.add(t.key());
        if (t.level < FarTile.TOP_LEVEL) reduce.putIfAbsent(t.key(), System.nanoTime());
    }

    /** 把一块合进上一级；{@code before} 以后才变的再等等，免得区块一个个来时反复算。 */
    private boolean reduceOne(long before) {
        long best = 0;
        int level = 99;
        for (var e : reduce.long2LongEntrySet()) if ((before == Long.MAX_VALUE || e.getLongValue() - before < 0) && FarTile.level(e.getLongKey()) < level) {
            best = e.getLongKey();
            level = FarTile.level(best);
        }
        if (level == 99) return false;
        reduce.remove(best);
        FarTile t = tile(best, false);
        if (t == null) return true;
        FarTile up = tile(FarTile.key(level + 1, t.x >> 1, t.z >> 1), true);
        if (up.reduce(t)) touched(up);
        return true;
    }

    private boolean meshOne() {
        long key = 0;
        double best = Double.MAX_VALUE;
        for (var e : wanted.entrySet()) if (e.getValue() < best) {
            best = e.getValue();
            key = e.getKey();
        }
        if (best == Double.MAX_VALUE) return false;
        wanted.remove(key);
        FarTile t = tile(key, false);
        FarMesh m;
        if (t == null) m = new FarMesh(key, FarTile.EMPTY, new int[6], 0, 0, 0, 0);
        else {
            int l = t.level;
            m = FarMesh.build(t, new FarTile[]{tile(FarTile.key(l, t.x, t.z - 1), false), tile(FarTile.key(l, t.x, t.z + 1), false),
                    tile(FarTile.key(l, t.x - 1, t.z), false), tile(FarTile.key(l, t.x + 1, t.z), false)}, minY);
        }
        built.add(m);
        meshed.incrementAndGet();
        return true;
    }

    private @Nullable FarTile tile(long key, boolean create) {
        FarTile t = tiles.get(key);
        if (t != null) return t;
        if (!absent.contains(key)) t = store.load(key);
        if (t == null) {
            if (!create) {
                if (absent.size() > 100_000) absent.clear();
                absent.add(key);
                return null;
            }
            absent.remove(key);
            t = new FarTile(FarTile.level(key), FarTile.x(key), FarTile.z(key));
        }
        tiles.put(key, t);
        if (tiles.size() > CACHE) {
            Iterator<FarTile> it = tiles.values().iterator();
            FarTile old = it.next();
            if (old.dirty) store.save(old);
            it.remove();
        }
        return t;
    }
}
