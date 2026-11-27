package com.gaodynasty.gdynworld.internal.npc.task;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Walk to a point using vanilla pathfinding. Long trips are split into legs (vanilla paths are
 * limited by the follow-range attribute); paths are refreshed periodically so the NPC reacts to
 * terrain changes. Gives up if it makes no progress for a while.
 */
public class MoveTask implements NpcTask {
    private static final double ARRIVE_DISTANCE = 0.3;
    private static final double FINAL_APPROACH = 2.0;
    private static final double MAX_LEG = 40.0;
    private static final int REPATH_INTERVAL = 20;
    private static final int STUCK_LIMIT = 100;
    private static final double SPEED = 1.0;

    private final Vec3 target;
    private int repathIn;
    private int stuckTicks;
    private double bestDistance = Double.MAX_VALUE;

    public MoveTask(Vec3 target) {
        this.target = target;
    }

    public Vec3 target() {
        return target;
    }

    @Override
    public void start(GdynNpc npc) {
        repath(npc);
    }

    @Override
    public boolean tick(GdynNpc npc) {
        double distance = horizontalDistance(npc);
        boolean sameLevel = Math.abs(npc.getY() - target.y) < 1.5;
        if (distance < ARRIVE_DISTANCE && sameLevel) {
            return true;
        }

        if (distance < bestDistance - 0.1) {
            bestDistance = distance;
            stuckTicks = 0;
        } else if (++stuckTicks > STUCK_LIMIT) {
            return true; // can't get there; stop rather than walk into a wall forever
        }

        if (distance < FINAL_APPROACH && sameLevel) {
            // Pathfinding only gets "into the right block"; walk the last bit straight onto the
            // exact point with vanilla's move control (same thing navigation uses per node).
            npc.getNavigation().stop();
            npc.getMoveControl().setWantedPosition(target.x, target.y, target.z, SPEED);
        } else if (--repathIn <= 0 || npc.getNavigation().isDone()) {
            repath(npc);
        }
        return false;
    }

    @Override
    public void stop(GdynNpc npc) {
        npc.getNavigation().stop();
    }

    @Override
    public NpcActivity activity() {
        return NpcActivity.MOVING;
    }

    @Override
    public BlockPos displayTarget() {
        return BlockPos.containing(target);
    }

    private void repath(GdynNpc npc) {
        repathIn = REPATH_INTERVAL;
        Vec3 goal = target;
        double distance = horizontalDistance(npc);
        if (distance > MAX_LEG) {
            // Next leg: a point MAX_LEG blocks toward the target, on the surface.
            double f = MAX_LEG / distance;
            double x = npc.getX() + (target.x - npc.getX()) * f;
            double z = npc.getZ() + (target.z - npc.getZ()) * f;
            BlockPos column = BlockPos.containing(x, npc.getY(), z);
            double y = npc.level().isLoaded(column)
                    ? npc.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ())
                    : npc.getY();
            goal = new Vec3(x, y, z);
        }
        // Exact block for the final leg; intermediate legs may end anywhere near their point.
        npc.getNavigation().moveTo(goal.x, goal.y, goal.z, goal == target ? 0 : 2, SPEED);
    }

    private double horizontalDistance(GdynNpc npc) {
        double dx = target.x - npc.getX();
        double dz = target.z - npc.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }
}
