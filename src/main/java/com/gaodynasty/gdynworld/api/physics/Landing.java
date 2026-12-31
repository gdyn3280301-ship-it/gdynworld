package com.gaodynasty.gdynworld.api.physics;

import com.gaodynasty.gdynworld.api.script.Signal;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server thread, immediately before vanilla fallOn. A listener may adjust the
 * equivalent fall distance for this contact. Never apply a second hit here.
 * Distances are blocks, downward speed is positive blocks/second (20 TPS).
 */
public final class Landing {
    public static final Signal<Landing> CONTACT = new Signal<>("lordera:landing");
    /** After vanilla has processed fallOn. Use for side effects, not damage adjustment. */
    public static final Signal<Landing> LANDED = new Signal<>("lordera:landed");
    public record Surface(Vec3 normal, Vec3 velocity, boolean platform) {
        public static final Surface GROUND = new Surface(new Vec3(0, 1, 0), Vec3.ZERO, false);
    }

    public final Surface surface;
    /** World velocity in blocks/second, measured from accepted movement. */
    public final Vec3 incoming;
    /** World or the block space containing support. */
    public final ServerLevel level;
    public final LivingEntity entity;
    public final BlockPos support;
    public final BlockState state;
    /** Last free descent speed before entering water or reaching dry ground. */
    public final double speed;
    /** Vertical distance actually travelled through water during this descent. */
    public final double waterDepth;
    public final float vanillaDistance;
    private float distance;

    public Landing(LivingEntity entity, BlockPos support, BlockState state, Vec3 incoming, double waterDepth) {
        this.entity = entity;
        this.support = support.immutable();
        var space = com.gaodynasty.gdynworld.internal.physics.space.FarZone.space(entity.level(), support);
        this.level = space instanceof ServerLevel sl ? sl : (ServerLevel) entity.level();
        this.state = space == null ? state : space.getBlockState(support);
        this.surface = com.gaodynasty.gdynworld.internal.physics.movement.Movement.landingSurface(entity);
        this.incoming = incoming;
        this.speed = Math.max(0, -incoming.y);
        this.waterDepth = waterDepth;
        distance = vanillaDistance = entity.fallDistance;
    }

    /** Closing speed along the contact normal, including deck rotation. */
    public double normalSpeed() {
        return Math.max(0, surface.velocity().subtract(incoming).dot(surface.normal()));
    }

    /** Existing block material response. Stone is 1. */
    public double hardness() {
        return com.gaodynasty.gdynworld.internal.physics.backend.Materials.hard(state);
    }

    public float distance() { return distance; }

    public void distance(double blocks) {
        if (Double.isFinite(blocks) && blocks >= 0 && blocks <= Float.MAX_VALUE) distance = (float) blocks;
    }
}
