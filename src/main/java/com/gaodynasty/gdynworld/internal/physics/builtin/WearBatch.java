package com.gaodynasty.gdynworld.internal.physics.builtin;

import com.gaodynasty.gdynworld.api.physics.PhysicsRule;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.damage.DamageStore;
import com.gaodynasty.gdynworld.internal.physics.heat.HeatStore;
import com.gaodynasty.gdynworld.internal.physics.solver.World;
import com.gaodynasty.gdynworld.internal.physics.space.Piece;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Solver thread records only numbers. Resolve local cells after joining, before impact callbacks can split bodies. */
final class WearBatch implements World.Wear {
    private static final double WEAR_RATE = .12;
    // Effective hardness in stone units for an unmodelled suspension tyre.
    private static final double TYRE = .68;
    private record Sample(int a, int b, double ax, double ay, double az, double bx, double by, double bz,
                          double work, float friction, boolean wheel) {}
    private record Cell(ServerLevel level, BlockPos pos, BlockState state) {}
    private static final class Sum { double damage, heat; }

    private final ArrayList<Sample> samples = new ArrayList<>();
    private final Map<Cell, Sum> totals = new LinkedHashMap<>();

    @Override public void contact(int a, int b, double ax, double ay, double az, double bx, double by, double bz,
                                  double work, float friction, boolean wheel) {
        if (work > 0 && Double.isFinite(work)) samples.add(new Sample(a,b,ax,ay,az,bx,by,bz,work,friction,wheel));
    }

    private static Cell cell(BuiltinWorld world, int id, double x, double y, double z) {
        if (id == 0) {
            BlockPos pos = BlockPos.containing(x,y,z);
            if (!world.level.hasChunkAt(pos)) return null;
            BlockState state = world.level.getBlockState(pos);
            if (state.isAir() || state.getCollisionShape(world.level, pos).isEmpty()) return null;
            return new Cell(world.level, pos, state);
        }
        BuiltinBody body = world.at(id);
        if (body == null || !body.active() || body.pieces().isEmpty()) return null;
        Vec3 local = new Vec3(body.cx + x, body.cy + y, body.cz + z);
        for (Piece piece : body.pieces()) {
            BlockPos pos = BlockPos.containing(piece.local().local(local));
            BlockState state = piece.get(pos);
            if (!state.isAir()) return new Cell(piece.level(), piece.at(pos).immutable(), state);
        }
        return null;
    }

    boolean gather(BuiltinWorld world) {
        for (Sample s : samples) {
            Cell a = s.wheel ? null : cell(world,s.a,s.ax,s.ay,s.az);
            Cell b = cell(world,s.b,s.bx,s.by,s.bz);
            if (a == null && b == null) continue;
            double ha = s.wheel ? TYRE : a == null ? 0 : Materials.tough(a.state);
            double hb = b == null ? 0 : Materials.tough(b.state);
            if (a != null) collect(a, ha, hb, s);
            if (b != null) collect(b, hb, ha, s);
        }
        samples.clear();
        return !totals.isEmpty();
    }

    private void collect(Cell target, double hardness, double tool, Sample s) {
        Sum sum = totals.computeIfAbsent(target, key -> new Sum());
        sum.heat += .5 * s.work * s.friction;
        // A collider without a known material cannot cut. Equal materials abrade slowly.
        if (tool < hardness || target.state.hasBlockEntity()) return;
        double cost = DamageStore.cost(target.state);
        if (!(cost > 0) || !Double.isFinite(cost)) return;
        double bite = Math.min(1, tool / hardness - .9);
        sum.damage += WEAR_RATE * bite * s.work / cost;
    }

    boolean apply(ServerLevel world) {
        boolean changed = false;
        for (var entry : totals.entrySet()) {
            Cell c = entry.getKey();
            Sum sum = entry.getValue();
            if (c.level == world && !world.hasChunkAt(c.pos)) continue;
            if (c.level.getBlockState(c.pos) != c.state) continue;
            if (sum.heat > 0 && PhysicsRule.HEAT.on()) HeatStore.add(c.level, c.pos, sum.heat);
            if (com.gaodynasty.gdynworld.internal.physics.backend.Materials.penetrable(c.state,c.level!=world)) continue;
            if (sum.damage <= 0 || !PhysicsRule.WEAR.on() || !DamageStore.fair(c.level, c.pos)) continue;
            // Persistent cracks stop at .99. A continuous light cut must still finish the last percent.
            double delta = DamageStore.get(c.level, c.pos) >= .99F ? 1 : sum.damage;
            if (DamageStore.add(c.level, c.pos, delta, 1, true) >= 1 && c.level == world) changed = true;
        }
        return changed;
    }
}
