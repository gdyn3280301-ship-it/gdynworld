package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.building.BuildingManager;
import com.gaodynasty.gdynworld.internal.building.Housing;
import com.gaodynasty.gdynworld.internal.economy.Stock;
import com.gaodynasty.gdynworld.internal.economy.SupplyDemandBoard;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * 建筑的生产：效用 AI 的行为树，宿主是建筑。几个 {@link Recipe} 是候选，按评分挑一个做：
 * <ol>
 *   <li><b>选</b>：没在做的时候按评分挑最高的（评分 ≤ 0 的不做）；</li>
 *   <li><b>备料</b>：原料不够就声明需求（调度派人送来），等齐；等太久重新选；</li>
 *   <li><b>做</b>：原料齐、职位有人在岗时计时，同时声明预计产出；</li>
 *   <li><b>交付</b>：时间到了扣原料、放产物进库存（放不下就等）。</li>
 * </ol>
 * 配方是只读声明：{@link #producers} 按资源查哪些建筑能产（静态供需分析）。
 * <p>
 * 推荐的修改点 {@code lordera:production}：建筑上挂的脚本可以 {@code @Around("tree:lordera:production")} 拿到原来的 {@code Production}，
 * 用 {@link #withRecipe} / {@link #withCandidate} 加候选，或 {@link #withOverride} 在评分前直接指定配方。
 * <pre>{@code
 * @Effect(interval = 20)
 * public static class Forge extends ProductionSkill {
 *     public Production production() {
 *         return Production.of(SWORD, AXE);
 *     }
 * }
 * }</pre>
 */
public final class Production {
    /** 一个候选：评分和配方。 */
    public record Choice(double score, Recipe recipe) {}

    private static final int RETHINK_TICKS = 600;
    private static final int SLOT = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.treeSlot("lordera:production");
    /** 静态供需分析：建筑 → 它的配方（选的时候更新）。 */
    private static final Map<UUID, List<Recipe>> INDEX = new java.util.concurrent.ConcurrentHashMap<>();

    static {
        HookPoints.declare("lordera:production", "hook.gdynworld.production");
    }

    private final List<Recipe> recipes;
    private final List<Function<BuildingInstance, Choice>> candidates;
    private final List<Function<BuildingInstance, Recipe>> overrides;
    private final Map<UUID, State> states = new HashMap<>();

    private static final class State {
        @Nullable
        Recipe recipe;
        int progress;
        int waited;
        final List<Object> declared = new ArrayList<>();
    }

    private Production(List<Recipe> recipes, List<Function<BuildingInstance, Choice>> candidates,
                       List<Function<BuildingInstance, Recipe>> overrides) {
        this.recipes = List.copyOf(recipes);
        this.candidates = List.copyOf(candidates);
        this.overrides = List.copyOf(overrides);
    }

    public static Production of(Recipe... recipes) {
        return new Production(List.of(recipes), List.of(), List.of());
    }

    /** 加一个配方（按它自己的评分参与）。 */
    public Production withRecipe(Recipe recipe) {
        var next = new ArrayList<>(recipes);
        next.add(recipe);
        return new Production(next, candidates, overrides);
    }

    /** 加一个候选：返回 null 或评分 ≤ 0 表示这次不参与。 */
    public Production withCandidate(Function<BuildingInstance, Choice> candidate) {
        var next = new ArrayList<>(candidates);
        next.add(candidate);
        return new Production(recipes, next, overrides);
    }

    /** 在评分前直接指定配方（返回 null 继续评分）。新的先于旧的。 */
    public Production withOverride(Function<BuildingInstance, Recipe> rule) {
        var next = new ArrayList<Function<BuildingInstance, Recipe>>();
        next.add(rule);
        next.addAll(overrides);
        return new Production(recipes, candidates, next);
    }

    /** 已知配方（声明，不含动态候选）。 */
    public List<Recipe> recipes() {
        return recipes;
    }

    /** 这座建筑正在做的配方（没在做是 null）。 */
    @Nullable
    public Recipe current(BuildingInstance b) {
        State s = states.get(b.id());
        return s != null ? s.recipe : null;
    }

    /** 这座建筑当前配方的进度 0～1。 */
    public float progress(BuildingInstance b) {
        State s = states.get(b.id());
        return s == null || s.recipe == null ? 0 : Math.min(1, s.progress / (float) s.recipe.ticks());
    }

    // ---- 运行 ----

    /** 推进 {@code dt} 刻（一般由 {@link ProductionSkill} 的被动效果按间隔调）。 */
    public void tick(ServerLevel level, BuildingInstance b, int dt) {
        if (!b.functional()) {
            stop(b);
            return;
        }
        Production self = configured(level, b);
        INDEX.put(b.id(), self.recipes);
        State s = states.computeIfAbsent(b.id(), k -> new State());
        if (s.recipe == null) {
            s.recipe = self.choose(b);
            s.progress = 0;
            s.waited = 0;
            if (s.recipe == null) {
                undeclare(s);
                return;
            }
        }
        Recipe r = s.recipe;
        // 备料：缺的声明成需求（调度按缺口派人送）
        boolean ready = true;
        undeclare(s);
        for (var e : r.inputs().entrySet()) {
            if (Stock.amount(level, b, e.getKey()) < e.getValue()) {
                ready = false;
            }
            Object key = new Object();
            SupplyDemandBoard.put(key, new SupplyDemandBoard.Decl(SupplyDemandBoard.Dir.NEED, b, e.getKey(), e.getValue(), Urgency.NORMAL,
                    Set.of(Channel.HAUL, Channel.REMOTE)));
            s.declared.add(key);
        }
        if (!ready) {
            s.waited += dt;
            if (s.waited >= RETHINK_TICKS) {
                s.recipe = null;   // 等太久：下次重新选（也许别的配方现在能做）
            }
            return;
        }
        if (r.role() != null && Housing.occupants(b, r.role()) <= 0) {
            return;   // 没人在岗
        }
        for (var e : r.outputs().entrySet()) {   // 预计产出：只是计划信息，进了库存才算供给
            Object key = new Object();
            SupplyDemandBoard.put(key, new SupplyDemandBoard.Decl(SupplyDemandBoard.Dir.PREDICT, b, e.getKey(), e.getValue(), Urgency.LOW, Set.of()));
            s.declared.add(key);
        }
        s.progress += dt;
        if (s.progress < r.ticks()) {
            return;
        }
        // 交付：先模拟，放得下、原料还在才真做
        for (var e : r.outputs().entrySet()) {
            if (Stock.insert(level, b, e.getKey(), e.getValue(), true) < e.getValue()) {
                return;   // 放不下：等有人取走
            }
        }
        for (var e : r.inputs().entrySet()) {
            if (Stock.extract(level, b, e.getKey(), e.getValue(), true) < e.getValue()) {
                s.progress = 0;   // 原料被拿走了：重新备料
                return;
            }
        }
        r.inputs().forEach((res, n) -> Stock.extract(level, b, res, n, false));
        r.outputs().forEach((res, n) -> Stock.insert(level, b, res, n, false));
        undeclare(s);
        s.recipe = null;
        s.progress = 0;
    }

    /** 停下（建筑不运作了、脚本卸了）：撤掉声明，进度清零。 */
    public void stop(BuildingInstance b) {
        State s = states.remove(b.id());
        if (s != null) {
            undeclare(s);
        }
    }

    private static void undeclare(State s) {
        s.declared.forEach(SupplyDemandBoard::remove);
        s.declared.clear();
    }

    /** 让建筑上挂的脚本按修改点改一下（没人改就是自己）。 */
    private Production configured(ServerLevel level, BuildingInstance b) {
        Object out = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.wrapBuildingTree(level, b, SLOT, this);
        return out instanceof Production p ? p : this;
    }

    @Nullable
    private Recipe choose(BuildingInstance b) {
        for (var rule : overrides) {
            Recipe forced = rule.apply(b);
            if (forced != null) {
                return forced;
            }
        }
        Recipe best = null;
        double bestScore = 0;
        ServerLevel level = (ServerLevel) b.level();
        for (Recipe r : recipes) {
            double score = r.scoreFn() != null ? r.scoreFn().applyAsDouble(b) : defaultScore(level, b, r);
            if (score > bestScore) {
                best = r;
                bestScore = score;
            }
        }
        for (var c : candidates) {
            Choice choice = c.apply(b);
            if (choice != null && choice.score() > bestScore) {
                best = choice.recipe();
                bestScore = choice.score();
            }
        }
        return best;
    }

    /** 默认评分：产物库存还没到 cap 就想做（越少越想），原料已经齐的再加一点。 */
    private static double defaultScore(ServerLevel level, BuildingInstance b, Recipe r) {
        double want = 0;
        for (var e : r.outputs().entrySet()) {
            long have = Stock.amount(level, b, e.getKey());
            if (have < r.cap()) {
                want = Math.max(want, 1.0 - have / (double) r.cap());
            }
        }
        if (want <= 0) {
            return 0;
        }
        boolean stocked = r.inputs().entrySet().stream().allMatch(e -> Stock.amount(level, b, e.getKey()) >= e.getValue());
        return want + (stocked ? 0.5 : 0);
    }

    // ---- 静态供需分析 ----

    /** 这个维度里能产出 {@code res} 的建筑（按配方声明）。 */
    public static List<BuildingInstance> producers(ServerLevel level, Res res) {
        List<BuildingInstance> out = new ArrayList<>();
        var manager = BuildingManager.get(level);
        for (var e : INDEX.entrySet()) {
            if (e.getValue().stream().anyMatch(r -> r.outputs().containsKey(res))) {
                BuildingInstance b = manager.get(e.getKey());
                if (b != null) {
                    out.add(b);
                }
            }
        }
        return out;
    }

    /** 这座建筑按配方可能要的原料（所有配方的并集）。 */
    public static Set<Res> inputsOf(BuildingInstance b) {
        Set<Res> out = new HashSet<>();
        for (Recipe r : INDEX.getOrDefault(b.id(), List.of())) {
            out.addAll(r.inputs().keySet());
        }
        return out;
    }
}
