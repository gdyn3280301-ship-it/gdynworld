package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.task.NpcTask;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 施法命令：目标在施法距离外就先走过去（路线用技能的颜色），到了再检查一次能不能放，然后放。
 * 冷却和法力在<b>真正放出来那一刻</b>才扣；技能返回任务的，在那个任务成功结束时才扣。
 */
final class CastTask implements NpcTask {
    static final int DEFAULT_COLOR = 0xFFB07CFF;
    private static final int STUCK_LIMIT = 100;
    private static final int REPATH = 10;

    private final ScriptHost host;
    private final ScriptHost.SkillEntry entry;
    private final SkillTarget target;
    @Nullable
    private NpcTask inner;
    private boolean innerStarted;
    private boolean ok;
    @Nullable
    private String failReason;
    private int stuck;
    private int repathIn;
    private double best = Double.MAX_VALUE;

    /** 自己没有这个技能、借用 {@code host} 那份放的人：不扣消耗、不进冷却。 */
    private final boolean charge;
    /** 已经走到射程里（之后按技能的部位申请，拿到了才出手）。 */
    private boolean arrived;

    CastTask(ScriptHost host, ScriptHost.SkillEntry entry, SkillTarget target) {
        this(host, entry, target, true);
    }

    CastTask(ScriptHost host, ScriptHost.SkillEntry entry, SkillTarget target, boolean charge) {
        this.host = host;
        this.entry = entry;
        this.target = target;
        this.charge = charge;
    }

    /** 要不要先走过去（走的时候占腿；放出来那一刻按技能声明的部位，由技能返回的任务自己占）。 */
    private boolean approaches() {
        return entry.skill.walksTo() && entry.skill.range() > 0 && target.type() != TargetType.NONE;
    }

    @Override
    public long body() {
        if (inner != null) {
            return inner.body();
        }
        return approaches() && !arrived ? com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit() : entry.skill.body();
    }

    @Override
    public void start(GdynNpc npc) {
        if (approaches()) {
            npc.setPathPolicy(com.gaodynasty.gdynworld.internal.npc.ai.path.PathPolicy.BRIDGE);
        }
    }

    private boolean fail(String reason) {
        failReason = reason;
        ok = false;
        return true;
    }

    @Override
    public boolean tick(GdynNpc npc) {
        if (inner != null) {
            if (!innerStarted) {
                innerStarted = true;
                inner.start(npc);
            }
            if (inner.tick(npc)) {
                ok = inner.succeeded();
                failReason = ok ? null : inner.failReason();
                return true;
            }
            return false;
        }
        if (!host.alive || entry.broken) {
            return fail("gui.gdynworld.skill.broken");
        }
        if (!target.valid()) {
            return fail("fail.gdynworld.target_gone");
        }
        double range = entry.skill.range();
        Vec3 p = target.currentPos();
        if (approaches()) {
            double d = npc.position().distanceTo(p);
            if (d > range) {
                arrived = false;   // 目标走远了：回到「走过去」阶段（占腿）
                if (d < best - 0.25) {
                    best = d;
                    stuck = 0;
                } else if (++stuck > STUCK_LIMIT) {
                    return fail("fail.gdynworld.out_of_range");
                }
                if (--repathIn <= 0 || npc.getNavigation().isDone()) {
                    repathIn = REPATH;
                    npc.getNavigation().moveTo(p.x, p.y, p.z, 1.0);
                }
                return false;
            }
            npc.getNavigation().stop();
            npc.getLookControl().setLookAt(p);
            if (!arrived) {
                // 刚走到射程里：先换阶段（body() 改报技能声明的部位），这一刻不出手；下一刻仲裁拿到这些部位才放
                arrived = true;
                return false;
            }
        }
        String reason = charge || entry.skill.interacts() ? ScriptRuntime.blockReason(host, entry, target)   // 交互轮到时再查这座建筑
                : host.alive && !entry.broken ? null : "gui.gdynworld.skill.broken";
        if (reason == null && entry.skill.interacts() && target.building() != null
                && (!target.building().functional() || target.building().demolishing())) {
            reason = "message.gdynworld.housing_not_working";
        }
        if (reason != null) {
            return fail(reason);
        }
        NpcTask t = ScriptRuntime.begin(host, entry, npc, target, charge);
        if (entry.broken) {
            return fail("gui.gdynworld.skill.broken");
        }
        if (t == null) {
            ok = true;
            return true;
        }
        inner = t;
        return false;
    }

    @Override
    public void stop(GdynNpc npc) {
        try {
            if (inner != null && innerStarted) {
                innerStarted = false;
                inner.stop(npc);
            }
        } finally {
            dropped(npc);
        }
    }

    @Override
    public void dropped(GdynNpc npc) {
        if (entry.automaticTask == this) {
            entry.automaticTask = null;
        }
    }

    @Override
    public NpcActivity activity() {
        return inner != null ? inner.activity() : NpcActivity.MOVING;
    }

    @Override
    public String phase() {
        return inner != null ? inner.phase() : "phase.gdynworld.casting";
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        if (inner != null && inner.displayTarget() != null) {
            return inner.displayTarget();
        }
        return target.type() == TargetType.NONE ? null : BlockPos.containing(target.currentPos());
    }

    @Override
    public boolean succeeded() {
        return ok;
    }

    @Override
    @Nullable
    public String failReason() {
        return failReason;
    }

    @Override
    public int color() {
        return entry.skill.color() != 0 ? entry.skill.color() : DEFAULT_COLOR;
    }

    @Override
    public String label() {
        return "effect." + entry.key;
    }

    /** 技能返回的任务：成功结束时才扣法力、开始冷却。 */
    static final class Committing implements NpcTask {
        private final NpcTask task;
        private final ScriptHost host;
        private final ScriptHost.SkillEntry entry;
        private final boolean charge;

        Committing(NpcTask task, ScriptHost host, ScriptHost.SkillEntry entry, boolean charge) {
            this.task = task;
            this.host = host;
            this.entry = entry;
            this.charge = charge;
        }

        @Override
        public void start(GdynNpc npc) {
            task.start(npc);
        }

        @Override
        public boolean tick(GdynNpc npc) {
            if (task.tick(npc)) {
                if (task.succeeded() && charge) {
                    ScriptRuntime.commit(host, entry);
                }
                return true;
            }
            return false;
        }

        @Override
        public void stop(GdynNpc npc) {
            task.stop(npc);
        }

        @Override
        public NpcActivity activity() {
            return task.activity();
        }

        @Override
        public String phase() {
            return task.phase();
        }

        @Override
        public BlockPos displayTarget() {
            return task.displayTarget();
        }

        @Override
        public boolean succeeded() {
            return task.succeeded();
        }

        @Override
        public String failReason() {
            return task.failReason();
        }

        @Override
        public int color() {
            return task.color() != 0 ? task.color() : entry.skill.color() != 0 ? entry.skill.color() : DEFAULT_COLOR;
        }

        @Override
        public String label() {
            return "effect." + entry.key;
        }

        @Override
        public long body() {
            return entry.skill.body();
        }
    }
}
