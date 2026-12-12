package com.gaodynasty.gdynworld.internal.script;

import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * 技能返回的行为树外面包一层：成功结束时扣消耗、进冷却；名字和颜色用技能的。NPC、玩家、原版生物共用。
 */
final class Committing<A> implements Behavior<A> {
    private final Behavior<A> task;
    private final ScriptHost host;
    private final ScriptHost.SkillEntry entry;
    private final boolean charge;
    private boolean released;

    Committing(Behavior<A> task, ScriptHost host, ScriptHost.SkillEntry entry, boolean charge) {
        this.task = task;
        this.host = host;
        this.entry = entry;
        this.charge = charge;
        entry.inFlight++;   // 从放出来（可能还在排队）到结束都算在途
    }

    /** 结束了（成功、失败、被撤、没被接受）：在途数减一，只减一次。 */
    void release() {
        if (!released) {
            released = true;
            entry.inFlight = Math.max(0, entry.inFlight - 1);
            if (host.owner instanceof net.minecraft.server.level.ServerPlayer p) {
                PlayerSkills.sync(p);   // 「正在施放」马上消失
            }
        }
    }

    @Override
    public String work() {
        String w = entry.skill.spec().work();
        return w != null ? w : task.work();
    }

    @Override
    public void start(A a) {
        com.gaodynasty.gdynworld.api.script.Damage.pushContext(entry.skill.spec().tagSet());   // 这时打出的伤害带技能的标签
        try {
            task.start(a);
        } catch (Throwable t) {
            release();
            throw t;
        } finally {
            com.gaodynasty.gdynworld.api.script.Damage.popContext();
        }
    }

    @Override
    public Status tick(A a) {
        Status s;
        com.gaodynasty.gdynworld.api.script.Damage.pushContext(entry.skill.spec().tagSet());
        try {
            s = task.tick(a);
        } catch (Throwable t) {
            release();
            throw t;
        } finally {
            com.gaodynasty.gdynworld.api.script.Damage.popContext();
        }
        if (s == Status.SUCCESS && charge) {
            ScriptRuntime.commit(host, entry);
        }
        if (s != Status.RUNNING) {
            release();
        }
        return s;
    }

    @Override
    public void stop(A a) {
        try {
            task.stop(a);
        } finally {
            release();
        }
    }

    @Override
    public void resumed(A a) {
        task.resumed(a);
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
    public String failReason() {
        return task.failReason();
    }

    @Override
    public int color() {
        return task.color() != 0 ? task.color() : entry.skill.spec().color() != 0 ? entry.skill.spec().color() : CastTask.DEFAULT_COLOR;
    }

    @Override
    public String label() {
        return "effect." + entry.key;
    }

    @Override
    public long body() {
        return task.body();
    }

    @Override
    public long fullBody() {
        return task.fullBody();
    }

    @Override
    public long plannedBody(A a) {
        return task.plannedBody(a);
    }

    @Override
    public boolean endless() {
        return task.endless();
    }

    @Override
    public String kind() {
        return "skill";
    }

    @Override
    public List<? extends Behavior<A>> children() {
        return List.of(task);
    }
}
