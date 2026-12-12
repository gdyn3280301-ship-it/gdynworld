package com.gaodynasty.gdynworld.internal.npc.ai.move;

import com.gaodynasty.gdynworld.api.script.MoveMode;
import com.gaodynasty.gdynworld.api.script.MoveModes;
import com.gaodynasty.gdynworld.api.script.PathRequest;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.path.NpcNavigation;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** 地面移动（默认）：全部交给原版导航和原版移动控制（{@link NpcNavigation} 是原版地面导航的子类，加了清路和垫方块）。 */
public final class GroundMode implements MoveMode {
    public static final GroundMode INSTANCE = new GroundMode();
    static final double ARRIVE_DISTANCE = 0.3;
    static final double ARRIVE_HEIGHT = 0.6;
    static final double FINAL_APPROACH = 2.0;

    private GroundMode() {}

    @Override
    public String id() {
        return MoveModes.GROUND;
    }

    @Override
    public void enter(GdynNpc npc) {
        npc.useMotion(new NpcNavigation(npc, npc.level()), new MoveControl(npc));
        npc.setNoGravity(false);
    }

    @Override
    public void apply(GdynNpc npc, PathRequest req) {
        npc.setPathPolicy(req.dig ? PathPolicy.DIG_AND_BRIDGE : req.place ? PathPolicy.BRIDGE : PathPolicy.NONE);
        if (npc.getNavigation() instanceof NpcNavigation nav) {
            nav.setOpenDoors(req.openDoors);
        }
    }

    @Override
    public boolean pathTo(GdynNpc npc, Vec3 goal, int accuracy, double speed) {
        if (npc.getNavigation() instanceof NpcNavigation nav) {
            return nav.moveToAsync(goal.x, goal.y, goal.z, accuracy, speed);   // 后台线程找路
        }
        return npc.getNavigation().moveTo(goal.x, goal.y, goal.z, accuracy, speed);
    }

    @Override
    public boolean idle(GdynNpc npc) {
        return npc.getNavigation() instanceof NpcNavigation nav ? nav.idle() : npc.getNavigation().isDone();
    }

    @Override
    public void stop(GdynNpc npc) {
        npc.getNavigation().stop();
    }

    @Override
    public void steer(GdynNpc npc, Vec3 to, double speed) {
        npc.getNavigation().stop();
        npc.getMoveControl().setWantedPosition(to.x, to.y, to.z, speed);
    }

    @Override
    public boolean hands(GdynNpc npc, boolean granted) {
        if (npc.getNavigation() instanceof NpcNavigation nav) {
            nav.allowHands(granted);
            return nav.currentAction() != null;
        }
        return false;
    }

    /** 水平距离和高差（上台阶也算进展）。 */
    @Override
    public double remaining(GdynNpc npc, Vec3 target) {
        return Math.hypot(horizontal(npc, target), Math.abs(npc.getY() - target.y));
    }

    @Override
    public boolean arrived(GdynNpc npc, Vec3 target, double reach) {
        if (reach > 0) {
            return npc.position().distanceTo(target) <= reach + 0.5;
        }
        return horizontal(npc, target) < ARRIVE_DISTANCE && Math.abs(npc.getY() - target.y) <= ARRIVE_HEIGHT;
    }

    /** 同一层、很近、水平方向没东西挡着。 */
    @Override
    public boolean canSteer(GdynNpc npc, Vec3 target) {
        return horizontal(npc, target) < FINAL_APPROACH && Math.abs(npc.getY() - target.y) <= ARRIVE_HEIGHT
                && npc.level().noCollision(npc, npc.getBoundingBox().expandTowards(target.x - npc.getX(), 0, target.z - npc.getZ()));
    }

    /** 水平方向截一段，高度取那一列的地面。 */
    @Override
    public Vec3 leg(GdynNpc npc, Vec3 target, double maxLeg) {
        double distance = horizontal(npc, target);
        if (distance <= maxLeg) {
            return target;
        }
        double f = maxLeg / distance;
        double x = npc.getX() + (target.x - npc.getX()) * f;
        double z = npc.getZ() + (target.z - npc.getZ()) * f;
        BlockPos column = BlockPos.containing(x, npc.getY(), z);
        double y = npc.level().isLoaded(column)
                ? npc.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ())
                : npc.getY();
        return new Vec3(x, y, z);
    }

    static double horizontal(GdynNpc npc, Vec3 target) {
        double dx = target.x - npc.getX();
        double dz = target.z - npc.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }
}
