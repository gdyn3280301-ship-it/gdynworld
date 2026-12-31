package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.concurrent.Ticket;
import com.gaodynasty.gdynworld.internal.concurrent.Workers;
import com.gaodynasty.gdynworld.internal.npc.ai.path.SnapshotRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.jetbrains.annotations.Nullable;

import com.gaodynasty.gdynworld.internal.script.AsyncScopes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
import java.util.function.Function;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 把重的计算放到后台线程（领主纪元的线程池），算完回到服务端主线程。三步：<b>主线程拍快照 → 后台算 → 主线程用结果</b>。
 * <pre>{@code
 * // 消防员：找周围 3 个区块里的火（后台扫，调色板里没有火的段整段跳过），回到主线程再派人去灭
 * Async.findBlocks(level, new ChunkPos(npc.blockPosition()), 3, npc.getBlockY() - 8, npc.getBlockY() + 16,
 *         s -> s.is(BlockTags.FIRE), 32, npc, fires -> {
 *     if (!fires.isEmpty()) Autonomy.propose(npc, Autonomy.Urgency.HIGH, putOut(fires.get(0)));
 * });
 *
 * // 自己的计算：先拍，后台只读快照和自己算出来的数据
 * BlockSnapshot snap = Async.snapshot(level, box);
 * Async.run(npc, () -> planRoute(snap, start, goal), route -> follow(npc, route));
 * }</pre>
 * <b>后台那一段的规矩</b>（违反了会出很难查的并发问题）：
 * <ul>
 *   <li>只读快照（{@link BlockSnapshot}）和自己在主线程准备好的数据（坐标、数字、拷贝出来的列表）；</li>
 *   <li>不碰世界：不调 {@code level.getBlockState}、不读写实体 / 建筑 / 背包，不调别的脚本 API；</li>
 *   <li>不改共享的东西（静态字段、别的对象的字段）。要改都放在回调里（回调在主线程）。</li>
 * </ul>
 * 回调之前世界可能已经变了（隔了一刻左右），回调里按需要再查一次（{@link #findBlocks} 已经替你按当前世界复核过了）。
 * {@code owner} 是实体时，它没了（死了、卸载）回调就不调。
 */
public final class Async {
    private Async() {}

    /** Blocking. May run inline. Only touch detached inputs and disjoint output slots. */
    public static void parallelFor(int count, int grain, IntConsumer body) {
        Workers.parallelFor(count, grain, body);
    }

    public static void parallelFor(int count, IntConsumer body) {
        Workers.parallelFor(count, body);
    }

    /** Same-tick ordered map for expensive independent items. Returns a read-only list. */
    public static <S,T> List<T> mapAll(List<S> items, Function<? super S, ? extends T> solve) {
        return mapAll(items, 2, solve);
    }

    @SuppressWarnings("unchecked")
    public static <S,T> List<T> mapAll(List<S> items, int grain, Function<? super S, ? extends T> solve) {
        Objects.requireNonNull(solve);
        List<S> input = items instanceof java.util.RandomAccess ? items : new ArrayList<>(items);
        Object[] results = new Object[input.size()];
        parallelFor(results.length, grain, i -> results[i] = solve.apply(input.get(i)));
        return (List<T>) Collections.unmodifiableList(Arrays.asList(results));
    }

    static <S,T> CompletableFuture<List<T>> mapLater(List<S> items, Function<? super S, ? extends T> solve) {
        List<S> input = new ArrayList<>(items);
        return Workers.async(() -> Async.<S,T>mapAll(input, solve));
    }

    /** Copy the list on the server thread. Elements must already be immutable snapshots.
     * Closing the handle drops delivery, without interrupting a running solver. */
    public static <S,T> Subscription fanOut(ServerLevel level, List<S> items,
            Function<? super S, ? extends T> solve, Consumer<List<T>> apply) {
        List<S> input = new ArrayList<>(items);
        Channel<List<T>> once = channel(level);
        once.idle = once::close;
        try {
            once.submitIfIdle(() -> mapAll(input, solve), apply);
            return once;
        } catch (RuntimeException | Error e) {
            once.close();
            throw e;
        }
    }

    /** Server-thread single-flight handle. Close on host detach; reload/unload also revoke it. */
    public static <T> Channel<T> channel(ServerLevel level) { return new Channel<>(level); }

    public static final class Channel<T> implements Subscription {
        private final ServerLevel level;
        private boolean busy;
        private volatile boolean closed;
        private long generation;
        private Runnable idle;
        private Subscription listener;
        private Consumer<T> delivery;

        private Channel(ServerLevel level) {
            this.level = level;
            AsyncScopes.add(level, this);
        }

        private void check() {
            if (!level.getServer().isSameThread()) throw new IllegalStateException("Expected server thread");
        }

        public boolean busy() { check(); return busy; }

        /** Drop the current result. The worker still owns its input until it finishes. */
        public void invalidate() {
            check();
            generation++;
            delivery = null;
        }

        /** False means closed or still computing/delivering. Background failures are logged by Workers. */
        public boolean submitIfIdle(Supplier<T> work, Consumer<T> apply) {
            check();
            if (closed || busy) return false;
            Objects.requireNonNull(work);
            delivery = Objects.requireNonNull(apply);
            busy = true;
            long ticket = generation;
            try {
                Workers.async(work).whenComplete((value, error) -> {
                    // Do not enqueue a late value after the server's delivery queue was cleared.
                    if (!closed) Workers.onServer(() -> finish(ticket, value, error));
                });
            } catch (RuntimeException | Error e) {
                delivery = null;
                busy = false;
                throw e;
            }
            return true;
        }

        private void finish(long ticket, T value, Throwable error) {
            if (closed) return;
            try {
                if (error == null && ticket == generation) delivery.accept(value);
            } finally {
                busy = false;
                delivery = null;
                if (idle != null) idle.run();
            }
        }

        @Override public void close() {
            if (closed) return;
            check();
            closed = true;
            busy = false;
            delivery = null;
            idle = null;
            AsyncScopes.remove(this);
            if (listener != null) {
                listener.close();
                listener = null;
            }
        }
    }

    /** Initial capture plus latest-only refresh on Cell changes. Capture and apply run on the
     * server thread. Change the revision for every input mutation. A failed revision is retried
     * only after another change. Close on host detach, e.g. own(Async.derived(...)). */
    public static <S,T> Subscription derived(ServerLevel level, Cell<?> revision, Supplier<S> capture,
            Function<? super S, ? extends T> solve, Consumer<T> apply) {
        Objects.requireNonNull(capture);
        Objects.requireNonNull(solve);
        Objects.requireNonNull(apply);
        Objects.requireNonNull(revision);
        Channel<T> channel = channel(level);
        class Latest {
            boolean queued, started;
            long seen;

            void schedule() {
                if (channel.closed || queued || channel.busy) return;
                if (started && revision.version() == seen) return;
                queued = true;
                Workers.onServer(this::start);
            }

            void start() {
                queued = false;
                if (channel.closed) return;
                long version = revision.version();
                if (started && version == seen) return;
                seen = version;
                started = true;
                S snapshot = capture.get();
                channel.submitIfIdle(() -> solve.apply(snapshot), result -> {
                    if (revision.version() == version && !channel.closed) apply.accept(result);
                });
            }
        }
        Latest latest = new Latest();
        try {
            channel.idle = latest::schedule;
            channel.listener = revision.changes().on(ignored -> latest.schedule());
            latest.schedule();
            return channel;
        } catch (RuntimeException | Error e) {
            channel.close();
            throw e;
        }
    }


    /** 主线程：拍一块区域的方块快照（最多 {@value SnapshotRegion#MAX_SECTIONS} 段，区块段拷贝有缓存，重复拍很便宜）。 */
    public static BlockSnapshot snapshot(ServerLevel level, BoundingBox box) {
        return new SnapshotRegion(level, box);
    }

    /** 主线程：以一个区块为中心、半径 {@code radius} 个区块、高度 {@code minY..maxY} 的快照。 */
    public static BlockSnapshot snapshot(ServerLevel level, ChunkPos center, int radius, int minY, int maxY) {
        return snapshot(level, box(level, center, radius, minY, maxY));
    }

    private static BoundingBox box(ServerLevel level, ChunkPos center, int radius, int minY, int maxY) {
        int lo = Math.max(level.getMinBuildHeight(), Math.min(minY, maxY)), hi = Math.min(level.getMaxBuildHeight() - 1, Math.max(minY, maxY));
        return new BoundingBox((center.x - radius) << 4, lo, (center.z - radius) << 4, ((center.x + radius) << 4) + 15, hi, ((center.z + radius) << 4) + 15);
    }

    /** 后台算 {@code work}，主线程收 {@code done}（{@code work} 出错时记日志、不回调）。 */
    public static <T> void run(Supplier<T> work, Consumer<T> done) {
        Workers.deliver(Workers.async(work), Ticket.ALWAYS, done);
    }

    /** 同上；{@code owner} 没了（死了、卸载）就不回调。 */
    public static <T> void run(@Nullable Entity owner, Supplier<T> work, Consumer<T> done) {
        Workers.deliver(Workers.async(work), owner == null ? Ticket.ALWAYS : Ticket.whileTrue(() -> !owner.isRemoved()), done);
    }

    /**
     * 找方块：主线程拍快照，后台按调色板跳段扫，回到主线程按当前世界复核一遍（还加载着、还满足条件）再交给 {@code done}。
     * {@code what} 在后台线程上跑，只能看传进来的方块状态（比如 {@code s -> s.is(BlockTags.FIRE)}）。
     */
    public static void findBlocks(ServerLevel level, BoundingBox box, Predicate<BlockState> what, int limit,
                                  @Nullable Entity owner, Consumer<List<BlockPos>> done) {
        BlockSnapshot snap = snapshot(level, box);
        run(owner, () -> snap.find(what, limit), found -> {
            List<BlockPos> still = new ArrayList<>(found.size());
            for (BlockPos p : found) {
                if (level.isLoaded(p) && what.test(level.getBlockState(p))) {
                    still.add(p);
                }
            }
            done.accept(still);
        });
    }

    /** 同上，按区块范围（中心区块、半径几个区块、高度范围）。 */
    public static void findBlocks(ServerLevel level, ChunkPos center, int radius, int minY, int maxY, Predicate<BlockState> what, int limit,
                                  @Nullable Entity owner, Consumer<List<BlockPos>> done) {
        findBlocks(level, box(level, center, radius, minY, maxY), what, limit, owner, done);
    }

    /** 当前线程是不是后台线程（调试用：在不该碰世界的地方断言）。 */
    public static boolean offThread() {
        return Workers.onWorker();
    }
}
