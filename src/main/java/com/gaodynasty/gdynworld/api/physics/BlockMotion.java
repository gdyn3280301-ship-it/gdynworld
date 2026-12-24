package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.physics.Colliders.Pose;
import com.gaodynasty.gdynworld.api.physics.Colliders.Shape;
import com.gaodynasty.gdynworld.internal.physics.movement.BlockSweep;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Objects;

/**
 * Read-only queries against loaded world block collision shapes, on the server thread.
 * All distances in blocks. A delta is the whole requested translation (at most 32 blocks),
 * not a velocity. The orientation stays fixed during the query. No chunk ticket, handle,
 * entity collision or modification to blocks. Re-query after a pose or world change.
 */
public final class BlockMotion {
    private BlockMotion() {}

    /** Pure function, called at most once per candidate block per query.
     * 0 blocks, 1 passes through, (0,1) retains that fraction of remaining travel
     * at the first slowing contact. A continuous row cannot repeatedly multiply it. */
    @FunctionalInterface
    public interface Filter {
        double response(BlockPos pos, BlockState state);
    }

    /** Maximum automatic rise in blocks (0 disables, up to 2). */
    public record Options(double stepHeight, Filter filter) {
        public Options {
            if (!(stepHeight >= 0 && stepHeight <= 2)) throw new IllegalArgumentException("Step height outside [0,2]");
            Objects.requireNonNull(filter);
        }
        public Options(double stepHeight) { this(stepHeight, (pos,state) -> 0); }
    }
    public static final Options SOLID = new Options(0);

    public enum Status { OK, OVERLAP, UNLOADED, LIMIT }

    /** Normal points out of the obstacle. Fraction is local to the current sweep leg.
     * Part indices follow Shape order (boxes first, then meshes). Offset is cumulative
     * translation at impact, including completed slide/step legs. Obstacle is the actual
     * world-space voxel sub-box. The optional point calculation runs only on request. */
    public record Contact(BlockPos block, Vec3 normal, double fraction, double response,
                          int part, Vec3 offset, net.minecraft.world.phys.AABB obstacle) {
        /** Incoming speed along the blocking normal, in the supplied velocity units. */
        public double closingSpeed(Vec3 velocity) { return Math.max(0,-normal.dot(velocity)); }

        /** Representative world point for box contacts. Supply the original shape and
         * starting pose. Empty for meshes or when no common point can be recovered. */
        public java.util.Optional<Vec3> boxPoint(Shape shape, Pose start) {
            if(part>=shape.boxes().size()) return java.util.Optional.empty();
            return java.util.Optional.ofNullable(BlockSweep.boxPoint(start,shape.boxes().get(part),offset,obstacle));
        }
    }

    /** Path entries are successive cumulative offsets relative to the start, excluding zero.
     * Follow the legs in order, especially for steps. No motion is returned on failure.
     * OK means the query ran, even if a wall stopped all motion. */
    public record Result(Status status, List<Vec3> path, List<Contact> contacts, boolean stepped) {
        public Result {
            path = List.copyOf(path);
            contacts = List.copyOf(contacts);
        }
        public Vec3 delta() { return path.isEmpty() ? Vec3.ZERO : path.getLast(); }
        public boolean ok() { return status == Status.OK; }
    }

    /** Stop at first contact, including slowdown volumes. Zero delta tests initial overlap. */
    public static Result sweep(ServerLevel level, Shape shape, Pose start, Vec3 delta, Options options) {
        return BlockSweep.query(level,shape,start,delta,options,false);
    }

    /** Slide along blocking faces and optionally step from a supported surface. */
    public static Result slide(ServerLevel level, Shape shape, Pose start, Vec3 delta, Options options) {
        return BlockSweep.query(level,shape,start,delta,options,true);
    }
}
