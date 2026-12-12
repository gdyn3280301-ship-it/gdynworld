package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.economy.Stock;
import com.gaodynasty.gdynworld.internal.economy.Logistics;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 建筑的生产：效用 AI，宿主是建筑。候选是这座建筑声明的、写了 {@code ticks} 的转换（{@link Process#madeHere}），按评分挑一个做：
 * <ol>
 *   <li><b>选</b>：没在做的时候按评分挑最高的（评分 ≤ 0 的不做；写了工位 {@link Process#station} 的，建筑里要有这种方块）；</li>
 *   <li><b>备料</b>：只有正在做的那条对外要原料（调度派人送来），等齐；等太久重新选；</li>
 *   <li><b>做</b>：原料齐、职位有人在岗时计时；</li>
 *   <li><b>交付</b>：时间到了扣原料、放产物进库存（放不下就等）。产物进了库存就成了供给。</li>
 * </ol>
 * 不读原版工作台和配方表（会被别的模组改），一切按转换声明结算。谁能产什么查 {@link Processes#producers}。
 * <p>
 * 推荐的修改点 {@code lordera:production}：建筑上挂的脚本可以 {@code @Around("tree:lordera:production")} 拿到原来的 {@code Production}，
 * 用 {@link #withCandidate} 加候选，或 {@link #withOverride} 在评分前直接指定转换。
 */
public final class Production {
    /** 一个候选：评分和转换。 */
    public record Choice(double score, Process process) {}

    private static final int RETHINK_TICKS = 600;
    private static final int SLOT = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.treeSlot("lordera:production");
    /** 建筑 → 正在做的转换 ID（调度据此只对正在做的那条要原料）。 */
    private static final Map<UUID, String> CURRENT = new java.util.concurrent.ConcurrentHashMap<>();

    static {
        HookPoints.declare("lordera:production", "hook.gdynworld.production");
    }

    private final List<Function<BuildingInstance, Choice>> candidates;
    private final List<Function<BuildingInstance, Process>> overrides;
    private final Map<UUID, State> states = new HashMap<>();

    private static final class State {
        @Nullable
        Process process;
        int progress;
        int waited;
    }

    private Production(List<Function<BuildingInstance, Choice>> candidates, List<Function<BuildingInstance, Process>> overrides) {
        this.candidates = List.copyOf(candidates);
        this.overrides = List.copyOf(overrides);
    }

    /** 只做建筑声明的转换。 */
    public static Production declared() {
        return new Production(List.of(), List.of());
    }

    /** 加一个候选：返回 null 或评分 ≤ 0 表示这次不参与。 */
    public Production withCandidate(Function<BuildingInstance, Choice> candidate) {
        var next = new ArrayList<>(candidates);
        next.add(candidate);
        return new Production(next, overrides);
    }

    /** 在评分前直接指定转换（返回 null 继续评分）。新的先于旧的。 */
    public Production withOverride(Function<BuildingInstance, Process> rule) {
        var next = new ArrayList<Function<BuildingInstance, Process>>();
        next.add(rule);
        next.addAll(overrides);
        return new Production(candidates, next);
    }

    /** 这座建筑正在做的转换（没在做是 null）。 */
    @Nullable
    public Process current(BuildingInstance b) {
        State s = states.get(b.id());
        return s != null ? s.process : null;
    }

    /** 这条转换是不是这座建筑正在做的（调度用）。 */
    public static boolean isCurrent(BuildingInstance b, Process p) {
        return p.id().equals(CURRENT.get(b.id()));
    }

    /** 这座建筑当前转换的进度 0～1。 */
    public float progress(BuildingInstance b) {
        State s = states.get(b.id());
        return s == null || s.process == null ? 0 : Math.min(1, s.progress / (float) s.process.ticks());
    }

    // ---- 运行 ----

    /** 推进 {@code dt} 刻（一般由 {@link ProductionSkill} 的被动效果按间隔调）。 */
    public void tick(ServerLevel level, BuildingInstance b, int dt) {
        if (!b.functional()) {
            stop(b);
            return;
        }
        State s = states.computeIfAbsent(b.id(), k -> new State());
        if (s.process == null) {
            s.process = configured(level, b).choose(level, b);
            s.progress = 0;
            s.waited = 0;
            setCurrent(b, s.process);
            if (s.process == null) {
                return;
            }
        }
        Process p = s.process;
        boolean ready = p.inputs().entrySet().stream().allMatch(e -> Stock.amount(level, b, e.getKey()) >= e.getValue());
        if (!ready) {
            s.waited += dt;
            if (s.waited >= RETHINK_TICKS) {
                s.process = null;   // 等太久：下次重新选（也许别的转换现在能做）
                setCurrent(b, null);
            }
            return;
        }
        if (p.role() != null && Housing.occupants(b, p.role()) <= 0) {
            return;   // 没人在岗
        }
        s.progress += dt;
        if (s.progress < p.ticks()) {
            return;
        }
        // 交付：先模拟，放得下、原料还在才真做
        for (var e : p.outputs().entrySet()) {
            if (e.getKey().isStock() && Stock.insert(level, b, e.getKey(), e.getValue(), true) < e.getValue()) {
                return;   // 放不下：等有人取走
            }
        }
        for (var e : p.inputs().entrySet()) {
            if (Stock.extract(level, b, e.getKey(), e.getValue(), true) < e.getValue()) {
                s.progress = 0;   // 原料被拿走了：重新备料
                return;
            }
        }
        p.inputs().forEach((res, n) -> Stock.extract(level, b, res, n, false));
        p.outputs().forEach((res, n) -> {
            if (res.isStock()) {
                Stock.insert(level, b, res, n, false);
            }
        });
        s.process = null;
        s.progress = 0;
        setCurrent(b, null);
    }

    /** 停下（建筑不运作了、脚本卸了）：进度清零。 */
    public void stop(BuildingInstance b) {
        if (states.remove(b.id()) != null) {
            setCurrent(b, null);
        }
    }

    private static void setCurrent(BuildingInstance b, @Nullable Process p) {
        String before = p != null ? CURRENT.put(b.id(), p.id()) : CURRENT.remove(b.id());
        if (!java.util.Objects.equals(before, p != null ? p.id() : null)) {
            Logistics.touch(b);   // 要的原料变了
        }
    }

    /** 让建筑上挂的脚本按修改点改一下（没人改就是自己）。 */
    private Production configured(ServerLevel level, BuildingInstance b) {
        Object out = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.wrapBuildingTree(level, b, SLOT, this);
        return out instanceof Production p ? p : this;
    }

    @Nullable
    private Process choose(ServerLevel level, BuildingInstance b) {
        for (var rule : overrides) {
            Process forced = rule.apply(b);
            if (forced != null) {
                return forced;
            }
        }
        Process best = null;
        double bestScore = 0;
        for (Process p : Processes.of(b)) {
            if (!p.madeHere() || p.runs() <= 0 || !hasStation(level, b, p)) {
                continue;
            }
            double score = p.scoreFn() != null ? p.scoreFn().applyAsDouble(b) : defaultScore(level, b, p);
            if (score > bestScore) {
                best = p;
                bestScore = score;
            }
        }
        for (var c : candidates) {
            Choice choice = c.apply(b);
            if (choice != null && choice.score() > bestScore && hasStation(level, b, choice.process())) {
                best = choice.process();
                bestScore = choice.score();
            }
        }
        return best;
    }

    /** 工位：建筑范围里有没有这种方块（只在选的时候查）。 */
    private static boolean hasStation(ServerLevel level, BuildingInstance b, Process p) {
        if (p.station() == null) {
            return true;
        }
        for (var pos : net.minecraft.core.BlockPos.betweenClosed(b.bounds().minX(), b.bounds().minY(), b.bounds().minZ(),
                b.bounds().maxX(), b.bounds().maxY(), b.bounds().maxZ())) {
            if (level.isLoaded(pos) && level.getBlockState(pos).is(p.station())) {
                return true;
            }
        }
        return false;
    }

    /** 默认评分：产物库存还没到 cap 就想做（越少越想），原料已经齐的再加一点。 */
    private static double defaultScore(ServerLevel level, BuildingInstance b, Process p) {
        double want = 0;
        for (var e : p.outputs().entrySet()) {
            if (!e.getKey().isStock()) {
                want = Math.max(want, 1.0);
                continue;
            }
            long have = Stock.amount(level, b, e.getKey());
            if (have < p.cap()) {
                want = Math.max(want, 1.0 - have / (double) p.cap());
            }
        }
        if (want <= 0) {
            return 0;
        }
        boolean stocked = p.inputs().entrySet().stream().allMatch(e -> Stock.amount(level, b, e.getKey()) >= e.getValue());
        return want + (stocked ? 0.5 : 0);
    }
}
