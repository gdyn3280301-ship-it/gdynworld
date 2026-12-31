package core.kit;

import com.gaodynasty.gdynworld.api.script.PerLevel;
import com.gaodynasty.gdynworld.api.script.ScriptPart;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Transient, server-thread state. Keys are local to each level, including moving structures.
 * Use an instance field for automatic Part cleanup. Static registries must clear on detach.
 * No chunk loads. Use a block entity or saved data for durable state. */
public final class BlockStore<T> extends ScriptPart {
    @FunctionalInterface public interface Visitor<T> {
        void visit(ServerLevel level, BlockPos pos, BlockState state, T value);
    }
    private static final class Entry<T> {
        final BlockPos pos;
        final T value;
        boolean removed;
        Entry(BlockPos pos, T value) { this.pos = pos; this.value = value; }
    }
    private static final class Bucket<T> {
        final Map<BlockPos, Entry<T>> byPos = new HashMap<>();
        List<Entry<T>> snapshot;
        List<Entry<T>> entries() {
            if (snapshot == null) snapshot = List.copyOf(byPos.values());
            return snapshot;
        }
    }

    private final Map<ServerLevel, Bucket<T>> levels = PerLevel.map();
    private final Supplier<T> create;
    private final Predicate<BlockState> matches;

    public BlockStore(Predicate<BlockState> matches, Supplier<T> create) {
        this.matches = Objects.requireNonNull(matches);
        this.create = Objects.requireNonNull(create);
    }

    public T get(ServerLevel level, BlockPos pos) {
        Bucket<T> bucket = levels.get(level);
        Entry<T> e = bucket == null ? null : bucket.byPos.get(pos);
        return e == null ? null : e.value;
    }

    /** Call from placement or discovery. Registration itself never reads a block. */
    public T getOrCreate(ServerLevel level, BlockPos pos) {
        Bucket<T> bucket = levels.computeIfAbsent(level, ignored -> new Bucket<>());
        Entry<T> e = bucket.byPos.get(pos);
        if (e == null) {
            e = new Entry<>(pos.immutable(), Objects.requireNonNull(create.get()));
            bucket.byPos.put(e.pos, e);
            bucket.snapshot = null;
        }
        return e.value;
    }

    public T remove(ServerLevel level, BlockPos pos) {
        Bucket<T> bucket = levels.get(level);
        Entry<T> e = bucket == null ? null : bucket.byPos.remove(pos);
        if (e == null) return null;
        e.removed = true;
        bucket.snapshot = null;
        if (bucket.byPos.isEmpty()) levels.remove(level);
        return e.value;
    }

    public void forEachLoaded(Visitor<T> visit) { forEachLoaded(visit, null); }

    /** Missing chunks retain data. Loaded nonmatches are pruned. Optional callback can clear
     * telemetry in either case and must be idempotent. Visitors may register/remove entries. */
    public void forEachLoaded(Visitor<T> visit, BiConsumer<ServerLevel,BlockPos> unavailable) {
        for (ServerLevel level : List.copyOf(levels.keySet())) {
            Bucket<T> bucket = levels.get(level);
            if (bucket == null) continue;
            for (Entry<T> e : bucket.entries()) {
                if (e.removed) continue;
                if (level.isLoaded(e.pos)) {
                    BlockState state = level.getBlockState(e.pos);
                    if (matches.test(state)) {
                        visit.visit(level, e.pos, state, e.value);
                        continue;
                    }
                    remove(level, e.pos);
                }
                if (unavailable != null) unavailable.accept(level, e.pos);
            }
        }
    }

    public void clear() {
        for (Bucket<T> bucket : levels.values()) for (Entry<T> e : bucket.byPos.values()) e.removed = true;
        levels.clear();
    }
    @Override public void onDetach(Object owner) { clear(); }
}
