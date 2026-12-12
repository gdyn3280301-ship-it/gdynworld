package com.gaodynasty.gdynworld.internal.player;

import com.gaodynasty.gdynworld.api.script.BodyParts;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Function;

/** 移动节点：开始和卡住时按 NPC 寻路算一条路，发给客户端自动走；目标挪远了重算。 */
public final class PlayerMove implements Behavior<ServerPlayer> {
    private final Function<ServerPlayer, Vec3> goal;
    @Nullable
    private final Entity entity;
    private final double reach;
    private final boolean endless;
    private final float speed;
    @Nullable
    private Vec3 planned;
    private Vec3 lastPos = Vec3.ZERO;
    private int stuck, failures, cooldown;
    private boolean moving;
    @Nullable
    private String reason;

    public PlayerMove(Function<ServerPlayer, Vec3> goal, @Nullable Entity entity, double reach, boolean endless, float speed) {
        this.goal = goal;
        this.entity = entity;
        this.reach = Math.max(0.5, reach);
        this.endless = endless;
        this.speed = speed;
    }

    @Override
    public void start(ServerPlayer p) {
        planned = null;
        stuck = failures = cooldown = 0;
        moving = false;
        reason = null;
        lastPos = p.position();
    }

    @Override
    public Status tick(ServerPlayer p) {
        if (entity != null && (!entity.isAlive() || entity.level() != p.level())) {
            reason = "fail.gdynworld.target_lost";
            return Status.FAILURE;
        }
        Vec3 g = goal.apply(p);
        if (p.position().distanceTo(g) <= reach) {
            if (moving) {
                PlayerControl.path(p, null, speed);
                moving = false;
                planned = null;
            }
            return endless ? Status.RUNNING : Status.SUCCESS;
        }
        stuck = p.position().distanceToSqr(lastPos) < 0.0025 ? stuck + 1 : 0;
        lastPos = p.position();
        if (cooldown > 0) {
            cooldown--;
        }
        boolean replan = planned == null || stuck >= 40 || planned.distanceTo(g) > Math.max(2, reach) && cooldown == 0;
        if (replan) {
            List<Vec3> path = PlayerPaths.find(p, g, (int) Math.floor(reach));
            if (path == null) {
                if (p.position().distanceTo(g) < 4) {
                    path = List.of(g);   // 很近又找不到（目标在半空、方块边上）：直线过去
                } else if (++failures >= 3) {
                    reason = "fail.gdynworld.no_path";
                    return Status.FAILURE;
                }
            }
            planned = g;
            stuck = 0;
            cooldown = 10;
            if (path != null) {
                PlayerControl.path(p, path, speed);
                moving = true;
            }
        }
        return Status.RUNNING;
    }

    @Override
    public void stop(ServerPlayer p) {
        if (moving) {
            PlayerControl.path(p, null, speed);
            moving = false;
        }
    }

    @Override
    public void resumed(ServerPlayer p) {
        planned = null;   // 暂停时路线交出去了：重算
        moving = false;
    }

    @Override
    public long body() {
        return BodyParts.LEGS.bit();
    }

    @Override
    public String phase() {
        return entity != null ? "phase.gdynworld.approaching" : "phase.gdynworld.pathing";
    }

    @Override
    public String failReason() {
        return reason;
    }

    @Override
    public boolean endless() {
        return endless;
    }

    @Override
    public String kind() {
        return "player_move";
    }
}
