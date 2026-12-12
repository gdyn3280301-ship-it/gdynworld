package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 「这个 NPC 愿不愿意做这件事」的一次打分。调度派单（搬运、上工、上门）和自主决策（{@link Autonomy#propose}、看见敌人去打、
 * 闲着时的反应）都先问它；<b>玩家命令和被打还手不问</b>。
 * <p>
 * 分数是倍率，默认 1，先乘职业偏好（{@link Professions}）。附属在修改点 {@code lordera:decide/score} 里乘修正项或否决，核心不知道精力、忠诚、职业是什么：
 * <pre>{@code
 * @Around("tree:lordera:decide/score")
 * public Consider tired(ServerLevel level, Orig<Consider> orig) {
 *     Consider c = orig.call();
 *     float e = ENERGY.get(c.actor());
 *     if (Work.isLabor(c.work()) && e < 35) c.scale("mymod:tired", e / 35f);   // 越累越不想干
 *     if (Work.REST.equals(c.work())) c.scale("mymod:tired", 2 - e / 100f);   // 越累越想歇
 *     return c;
 * }
 * }</pre>
 * 怎么用分数：
 * <ul>
 *   <li>否决、或者分数低于 {@link #MIN}：这件事不做（不派给这个人 / 不提出）；</li>
 *   <li>调度挑人：分数按 {@code 16 × ln(分数)} 加到策略的分数上（乘 2 ≈ 近 11 格）；</li>
 *   <li>自主：分数小于 1 时按比例降低急迫（最低 1），大于 1 时提高（最多翻倍，自主的不会因此超过玩家命令）。</li>
 * </ul>
 * 每个 NPC 记最近 {@value #KEEP} 次打分（{@link #recent}），给诊断界面和创造附属看。
 */
public final class Consider {
    /** 这件事从哪来。 */
    public enum Source {
        /** 阵营派的：调度、上层协调者、HTN。 */
        FACTION,
        /** 自己的打算：自主提出、看见敌人、闲着时的反应、自己的需求去上门。 */
        SELF
    }

    /** 低于这个分数就当不愿意。 */
    public static final double MIN = 0.05;
    public static final int KEEP = 8;

    private static final Map<GdynNpc, ArrayDeque<Consider>> RECENT = new WeakHashMap<>();

    private final GdynNpc actor;
    @Nullable
    private final String work;
    private final Source source;
    @Nullable
    private final Process process;
    @Nullable
    private final Res res;
    private final int urgency;
    private final double distance;
    private final long time;
    private double score = 1;
    private final List<Factor> factors = new ArrayList<>(2);

    /** 一个修正项：来源 ID 和乘数（诊断界面要显示时再格式化）。 */
    public record Factor(String why, double factor) {
        @Override
        public String toString() {
            return why + " ×" + Math.round(factor * 100) / 100.0;
        }
    }
    @Nullable
    private String veto;

    private Consider(GdynNpc actor, @Nullable String work, Source source, @Nullable Process process, @Nullable Res res, int urgency, double distance) {
        this.actor = actor;
        this.work = work;
        this.source = source;
        this.process = process;
        this.res = res;
        this.urgency = urgency;
        this.distance = distance;
        this.time = actor.level().getGameTime();
    }

    /** 打一次分：过修改点 {@code lordera:decide/score}，记进最近的记录。 */
    public static Consider of(GdynNpc actor, @Nullable String work, Source source, @Nullable Process process, @Nullable Res res,
                              int urgency, double distance) {
        Consider c = new Consider(actor, work, source, process, res, urgency, distance);
        if (work != null) {   // 职业偏好（核心唯一内置的修正项；附属在修改点里再乘别的）
            double pref = Professions.preference(Professions.get(actor), work);
            if (pref != 1) {
                c.scale("lordera:profession", pref);
            }
        }
        if (actor.level() instanceof ServerLevel level) {
            c = HookPoints.wrap(level, "lordera:decide/score", c);
        }
        synchronized (RECENT) {
            ArrayDeque<Consider> q = RECENT.computeIfAbsent(actor, k -> new ArrayDeque<>(KEEP));
            if (q.size() >= KEEP) {
                q.removeFirst();
            }
            q.addLast(c);
        }
        return c;
    }

    /** 这个 NPC 最近几次打分（旧的在前；只读，给诊断和创造附属看）。 */
    public static List<Consider> recent(GdynNpc npc) {
        synchronized (RECENT) {
            ArrayDeque<Consider> q = RECENT.get(npc);
            return q == null ? List.of() : List.copyOf(q);
        }
    }

    // ---- 改 ----

    /** 乘一个修正项（{@code why} 是来源 ID，诊断里显示）。负数当 0。 */
    public Consider scale(String why, double factor) {
        double f = Math.max(0, factor);
        score *= f;
        factors.add(new Factor(why, f));
        return this;
    }

    /** 不做，原因是语言键（界面显示，比如「太累了」）。 */
    public Consider veto(String reasonKey) {
        veto = reasonKey;
        return this;
    }

    // ---- 读 ----

    public GdynNpc actor() {
        return actor;
    }

    @Nullable
    public String work() {
        return work;
    }

    public Source source() {
        return source;
    }

    /** 对应的转换（调度派的活才有）。 */
    @Nullable
    public Process process() {
        return process;
    }

    @Nullable
    public Res res() {
        return res;
    }

    /** 阵营给的 / 自己提出时的急迫（{@link Urgency} 的数）。 */
    public int urgency() {
        return urgency;
    }

    /** 离要去的地方多远（格；不知道是 0）。 */
    public double distance() {
        return distance;
    }

    public long time() {
        return time;
    }

    public double score() {
        return score;
    }

    public List<Factor> factors() {
        return Collections.unmodifiableList(factors);
    }

    @Nullable
    public String vetoReason() {
        return veto;
    }

    public boolean vetoed() {
        return veto != null;
    }

    /** 愿意做：没被否决、分数不低于 {@link #MIN}。 */
    public boolean accepted() {
        return veto == null && score >= MIN;
    }

    /** 调度挑人时加到策略分数上的量。 */
    public double rankBonus() {
        return 16 * Math.log(Math.max(score, 1.0E-6));
    }

    /** 自主时按分数调过的急迫：小于 1 按比例降（最低 1），大于 1 最多翻倍、自主的不超过玩家命令以下。 */
    public int adjustedPriority(int priority) {
        if (score == 1) {
            return priority;
        }
        int p = (int) Math.round(priority * Math.min(score, 2));
        p = Math.max(1, p);
        return priority < Autonomy.ORDER ? Math.min(p, Autonomy.ORDER - 1) : Math.max(p, priority);
    }

    @Override
    public String toString() {
        return "Consider[" + work + " " + source + " score=" + score + (veto != null ? " veto=" + veto : "") + " " + factors + "]";
    }
}
