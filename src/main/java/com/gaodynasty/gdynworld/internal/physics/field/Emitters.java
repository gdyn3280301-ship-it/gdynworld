package com.gaodynasty.gdynworld.internal.physics.field;

import com.gaodynasty.gdynworld.api.physics.BlockPiece;
import com.gaodynasty.gdynworld.api.physics.Colliders;
import com.gaodynasty.gdynworld.api.physics.RigidBody;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.backend.BodyBase;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 摆在世界里、装在物体上、长在方块里的一批力源，{@code T} 是它们各自的内容。 */
final class Emitters<T> {
    private record Key(ServerLevel level, BlockPos pos) {}

    static final class Source<T> {
        final @Nullable BodyBase on;
        /** 方块的才有。 */
        final @Nullable Key key;
        final @Nullable Block block;
        Vec3 at;
        T what;
        long until = Long.MAX_VALUE;

        // 这一刻的
        @Nullable BodyBase body;
        Colliders.Pose pose;

        private Source(@Nullable BodyBase on, @Nullable Key key, @Nullable Block block, Vec3 at, T what) {
            this.on = on;
            this.key = key;
            this.block = block;
            this.at = at;
            this.what = what;
        }
    }

    private static final class Bucket<T> {
        final List<Source<T>> placed = new ArrayList<>();
        final Map<Key, Source<T>> held = new HashMap<>();
    }

    private final Map<ServerLevel, Bucket<T>> levels = com.gaodynasty.gdynworld.api.script.PerLevel.map();

    private Bucket<T> bucket(ServerLevel level) {
        return levels.computeIfAbsent(level, l -> new Bucket<>());
    }

    boolean empty(ServerLevel level) {
        return !levels.containsKey(level);
    }

    void clear() {
        levels.clear();
    }

    /** {@code wrap} 拿到这个源和它的撤销，做出给脚本的句柄。 */
    <H extends AutoCloseable> H add(ScriptBase owner, ServerLevel level, @Nullable RigidBody on, Vec3 at, T what, java.util.function.BiFunction<Source<T>, Runnable, H> wrap) {
        if (on != null && !(on instanceof BodyBase b && b.active())) throw new IllegalStateException("Closed rigid body");
        finite(at);
        var s = new Source<>((BodyBase) on, null, null, at, what);
        bucket(level).placed.add(s);
        return owner.own(wrap.apply(s, () -> {
            var b = levels.get(level);
            if (b != null) b.placed.remove(s);
        }));
    }

    void hold(ServerLevel level, BlockPos pos, T what, int ticks) {
        var real = (ServerLevel) BlockPiece.realLevel(level);
        var key = new Key(level, pos.immutable());
        var held = bucket(real).held;
        var block = level.getBlockState(pos).getBlock();
        var s = held.get(key);
        if (s == null || s.block != block) held.put(key, s = new Source<>(null, key, block, Vec3.ZERO, what));
        s.what = what;
        s.until = real.getGameTime() + Math.max(1, ticks);
    }

    /** 还在的，位置都换成这一刻的。 */
    List<Source<T>> live(ServerLevel level) {
        var b = levels.get(level);
        if (b == null) return List.of();
        long now = level.getGameTime();
        List<Source<T>> out = new ArrayList<>(b.placed.size() + b.held.size());
        b.placed.removeIf(s -> s.on != null && !s.on.active());
        for (var s : b.placed) {
            if (s.on != null && !s.on.simulated()) continue;
            s.body = s.on;
            var p = s.on == null ? null : s.on.pose();
            s.pose = p == null ? new Colliders.Pose(s.at) : new Colliders.Pose(p.world(s.at), p.rotation());
            out.add(s);
        }
        for (var it = b.held.values().iterator(); it.hasNext(); ) {
            var s = it.next();
            Level in = s.key.level;
            if (s.until < now || !in.isLoaded(s.key.pos) || !in.getBlockState(s.key.pos).is(s.block)) {
                it.remove();
                continue;
            }
            var piece = BlockPiece.of(in, s.key.pos);
            if (piece == null) {
                if (in != level) {   // 船没了
                    it.remove();
                    continue;
                }
                s.body = null;
                s.pose = new Colliders.Pose(Vec3.atCenterOf(s.key.pos));
            } else {
                s.body = (BodyBase) piece.body();
                if (!s.body.simulated()) continue;
                var p = piece.pose();
                s.pose = new Colliders.Pose(p.world(Vec3.atCenterOf(piece.cell(s.key.pos))), new Quaterniond(p.rotation()));
            }
            out.add(s);
        }
        if (b.placed.isEmpty() && b.held.isEmpty()) levels.remove(level);
        return out;
    }

    static void finite(Vec3 v) {
        if (!Double.isFinite(v.lengthSqr())) throw new IllegalArgumentException("Not finite: " + v);
    }
}
