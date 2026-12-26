package com.gaodynasty.gdynworld.internal.co;

import com.gaodynasty.gdynworld.api.script.CoFailed;
import com.gaodynasty.gdynworld.internal.exec.Behavior;
import com.gaodynasty.gdynworld.internal.npc.task.NpcActivity;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 挂在执行者身上的协程：一个普通的行为树节点，执行器的仲裁、身体部位、听令、暂停、取消全都照旧。
 * {@code await(子行为)} 时子行为挂在这个节点下面，部位、阶段、子节点都报子行为的，等同一个边跑边决定下一步的顺序节点：
 * 换子行为时这一刻先让执行器按新部位申请，下一刻拿到了再开始。没有子行为时不占部位。
 * 计时按执行器推进的刻数（执行器暂停、分支被抢走时不数）。
 */
public class CoBehavior<A> extends CoDriver implements Behavior<A> {
    @Nullable
    private Behavior<A> child;
    /** 子行为还没开始（等下一刻拿到部位）。 */
    private boolean pending;
    private int remaining;
    private boolean ran;
    /** 这一轮跑过第一步没有。 */
    private boolean begun;

    CoBehavior(CoFrame f) {
        super(f);
    }

    @Override
    public void start(A actor) {
        if (ran) {
            // 同一个节点重新开始（重试、循环）：用最初的参数从头来
            f.restart();
            finished = false;
            failed = false;
            failReason = null;
        }
        ran = true;
        begun = false;
    }

    @Override
    public Status tick(A actor) {
        if (finished) return result();
        if (!begun) {
            begun = true;
            return advance() ? Status.RUNNING : result();
        }
        if (child != null) {
            if (pending) {
                pending = false;
                child.start(actor);
            }
            Status s = child.tick(actor);
            if (s == Status.RUNNING) return s;
            String reason = s == Status.FAILURE ? child.failReason() : null;
            Behavior<A> c = child;
            child = null;
            c.stop(actor);
            if (s == Status.FAILURE) f.failure = new CoFailed(reason);
            else f.result = s;
            return advance() ? Status.RUNNING : result();
        }
        CoFrame.Kind k = f.kind;
        if (k == CoFrame.Kind.SLEEP) {
            if (--remaining > 0) return Status.RUNNING;
            f.result = null;
        } else if (k == CoFrame.Kind.POLL) {
            try {
                if (((java.util.function.BooleanSupplier) f.arg).getAsBoolean()) f.result = true;
                else if (f.ticks < 0 || --remaining > 0) return Status.RUNNING;
                else timeout();
            } catch (RuntimeException e) {
                f.failure = e;
            }
        } else if (k == CoFrame.Kind.SIGNAL || k == CoFrame.Kind.CELL || k == CoFrame.Kind.ANY) {
            if (!woke) {
                if (f.ticks < 0 || --remaining > 0) return Status.RUNNING;
                timeout();
            }
        } else if (k != CoFrame.Kind.TICK && !woke) {
            return Status.RUNNING;   // 等值、后台结果、另一个协程
        }
        return advance() ? Status.RUNNING : result();
    }

    private Status result() {
        return failed ? Status.FAILURE : Status.SUCCESS;
    }

    @Override
    @SuppressWarnings("unchecked")
    boolean schedule() {
        switch (f.kind) {
            case NODE -> {
                child = (Behavior<A>) f.arg;
                pending = true;
            }
            case SLEEP -> {
                if (f.ticks <= 0) {
                    f.result = null;
                    return true;
                }
                remaining = f.ticks;
            }
            case SIGNAL, ANY, CELL, POLL -> remaining = f.ticks;
            default -> {}
        }
        return false;
    }

    @Override
    void onWake() {
        // 下一次推进时接着跑
    }

    @Override
    public void stop(A actor) {
        Behavior<A> c = child;
        child = null;
        if (c != null && !pending) {
            try {
                c.stop(actor);
            } catch (Throwable t) {
                LOGGER.error("Coroutine {} child failed to stop", f.method, t);
            }
        }
        pending = false;
        cancelFrame();
    }

    @Override
    public void resumed(A actor) {
        if (child != null && !pending) child.resumed(actor);
    }

    @Override
    public long body() {
        return child != null ? child.body() : 0L;
    }

    @Override
    public long fullBody() {
        return INHERIT;   // 事先不知道会等哪些子行为：排队时按全身算
    }

    @Override
    public long plannedBody(A actor) {
        return INHERIT;
    }

    @Override
    public String phase() {
        return child != null ? child.phase() : "";
    }

    @Override
    @Nullable
    public BlockPos displayTarget() {
        return child != null ? child.displayTarget() : null;
    }

    @Override
    @Nullable
    public NpcActivity activity() {
        return child != null ? child.activity() : null;
    }

    @Override
    @Nullable
    public String failReason() {
        return failReason;
    }

    @Override
    public List<? extends Behavior<A>> children() {
        return child != null ? List.of(child) : List.of();
    }

    @Override
    public String kind() {
        return "coroutine";
    }

    @Override
    public boolean expanded() {
        return f.started();
    }
}
