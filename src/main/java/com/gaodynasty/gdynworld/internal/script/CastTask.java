package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.api.script.SkillTarget;
import com.gaodynasty.gdynworld.api.script.TargetType;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import com.gaodynasty.gdynworld.internal.npc.ai.Node;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 施法命令：目标在施法距离外就先走过去（路线用技能的颜色），到了再检查一次能不能放，然后放。
 * 冷却和法力在<b>真正放出来那一刻</b>才扣；技能返回任务的，在那个任务成功结束时才扣。
 */
final class CastTask implements Node {
    static final int DEFAULT_COLOR = 0xFFB07CFF;
    private static final int STUCK_LIMIT = 100;

    private final ScriptHost host;
    private final ScriptHost.SkillEntry entry;
    private final SkillTarget target;
    @Nullable
    private Node inner;
    private boolean innerStarted;
    private boolean ok;
    @Nullable
    private String failReason;
    private int stuck;
    private double best = Double.MAX_VALUE;
    /** 走过去用的普通移动子树（跟随模式，带下令时的修饰）；只在走的阶段开着。 */
    @Nullable
    private Node walk;

    /** 自己没有这个技能、借用 {@code host} 那份放的人：不扣消耗、不进冷却。 */
    private final boolean charge;
    /** 已经走到射程里（之后按技能的部位申请，拿到了才出手）。 */
    private boolean arrived;

    @Override
    public String work() {
        return entry.skill.spec().work();
    }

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
        return entry.skill.spec().walkTo() && entry.skill.spec().range() > 0 && target.type() != TargetType.NONE;
    }

    @Override
    public long body() {
        if (inner != null) {
            return inner.body();
        }
        if (walk != null) {
            return walk.body();   // 走过去：照走路节点报（平时只占腿，清障时加手，拿到手才动手）
        }
        return approaches() && !arrived ? com.gaodynasty.gdynworld.api.script.BodyParts.LEGS.bit() : 0;   // 部位由技能返回的节点自己报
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
    public Status tick(GdynNpc npc) {
        return step(npc) ? (ok ? Status.SUCCESS : Status.FAILURE) : Status.RUNNING;
    }

    private boolean step(GdynNpc npc) {
        if (inner != null) {
            if (!innerStarted) {
                innerStarted = true;
                inner.start(npc);
            }
            Status s = inner.tick(npc);
            if (s != Status.RUNNING) {
                ok = s != Status.FAILURE;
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
        double range = entry.skill.spec().range();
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
                if (walk == null) {
                    walk = com.gaodynasty.gdynworld.internal.npc.ai.Moves.approachPos(n -> target.valid() ? target.currentPos() : null);
                    walk.start(npc);
                }
                if (walk.tick(npc) == Status.FAILURE) {
                    stopWalk(npc);
                    return fail("fail.gdynworld.target_gone");
                }
                return false;
            }
            stopWalk(npc);
            npc.getLookControl().setLookAt(p);
            if (!arrived) {
                // 刚走到射程里：先放掉腿，这一刻不出手。技能返回节点以后，下一刻按那个节点自己报的部位仲裁，拿到了才开始
                arrived = true;
                return false;
            }
        }
        String reason = charge || entry.skill.spec().interact() ? ScriptRuntime.blockReason(host, entry, target)   // 交互轮到时再查这座建筑
                : host.alive && !entry.broken ? null : "gui.gdynworld.skill.broken";
        if (reason == null && entry.skill.spec().interact() && target.building() != null
                && (!target.building().functional() || target.building().demolishing())) {
            reason = "message.gdynworld.housing_not_working";
        }
        if (reason != null) {
            return fail(reason);
        }
        Node t = ScriptRuntime.begin(host, entry, npc, target, charge);
        if (entry.broken) {
            return fail("gui.gdynworld.skill.broken");
        }
        if (t == null) {
            ok = true;
            return true;
        }
        inner = com.gaodynasty.gdynworld.internal.npc.ai.Nodes.withParams(b -> b.put(com.gaodynasty.gdynworld.api.script.Tasks.SKILL, target), t);   // 技能子树从参数表读这次的目标和参数
        return false;
    }


    // 只读查看：已经建好的那个子节点（没开始时没有，报未展开；不调工厂、不推进）
    @Override
    public java.util.List<? extends com.gaodynasty.gdynworld.internal.exec.Behavior<GdynNpc>> children() {
        return walk != null ? java.util.List.of(walk) : inner != null ? java.util.List.of(inner) : java.util.List.of();
    }

    @Override
    public boolean expanded() {
        return walk != null || inner != null;
    }

    private void stopWalk(GdynNpc npc) {
        if (walk != null) {
            Node w = walk;
            walk = null;
            w.stop(npc);   // 放回池子、停导航
        }
    }

    @Override
    public void resumed(GdynNpc npc) {
        if (walk != null) {
            walk.resumed(npc);
        } else if (inner != null && innerStarted) {
            inner.resumed(npc);
        }
    }

    @Override
    public void stop(GdynNpc npc) {
        stopWalk(npc);
        if (inner != null && innerStarted) {
            innerStarted = false;
            inner.stop(npc);
        }
    }

    @Override
    public NpcActivity activity() {
        NpcActivity a = inner != null ? inner.activity() : null;
        return a != null ? a : NpcActivity.MOVING;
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
    @Nullable
    public String failReason() {
        return failReason;
    }

    @Override
    public int color() {
        return entry.skill.spec().color() != 0 ? entry.skill.spec().color() : DEFAULT_COLOR;
    }

    @Override
    public String label() {
        return "effect." + entry.key;
    }
}
