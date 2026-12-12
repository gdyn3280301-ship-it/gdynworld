package com.gaodynasty.gdynworld.internal.npc.ai.move;

import com.gaodynasty.gdynworld.api.script.MoveMode;
import com.gaodynasty.gdynworld.api.script.MoveModes;
import com.gaodynasty.gdynworld.api.script.PathRequest;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy;
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.phys.Vec3;

/**
 * 飞行：原版 {@code FlyingPathNavigation}（三维寻路，蜜蜂、鹦鹉用的）+ {@code FlyingMoveControl}，无重力。
 * 速度读原版属性 {@code FLYING_SPEED}。距离按三维算，不挖不垫、不开门。
 */
public final class FlyMode implements MoveMode {
    public static final FlyMode INSTANCE = new FlyMode();

    private FlyMode() {}

    @Override
    public String id() {
        return MoveModes.FLY;
    }

    @Override
    public void enter(GdynNpc npc) {
        FlyingPathNavigation nav = new FlyingPathNavigation(npc, npc.level());
        nav.setCanOpenDoors(false);
        nav.setCanFloat(true);
        nav.setCanPassDoors(true);
        npc.useMotion(nav, new FlyingMoveControl(npc, 20, true));
        npc.setNoGravity(true);
    }

    @Override
    public void exit(GdynNpc npc) {
        npc.setNoGravity(false);
    }

    @Override
    public void apply(GdynNpc npc, PathRequest request) {
        npc.setPathPolicy(PathPolicy.NONE);
    }

    @Override
    public boolean pathTo(GdynNpc npc, Vec3 goal, int accuracy, double speed) {
        return npc.getNavigation().moveTo(goal.x, goal.y, goal.z, accuracy, speed);
    }

    @Override
    public boolean idle(GdynNpc npc) {
        return npc.getNavigation().isDone();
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
}
