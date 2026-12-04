package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToDoubleFunction;

/**
 * 一个生产配方：吃什么、出什么、要多久、要哪个职位的人在岗、多想做（评分）。{@link Production} 在几个配方里按效用评分挑一个做。
 * 配方是只读的声明，供需分析直接读它知道这座建筑能产什么、要什么。
 * <pre>{@code
 * Recipe.of("forge:sword")
 *       .in(Res.item(Items.IRON_INGOT), 2).in(Res.item(Items.STICK), 1)
 *       .out(Res.item(Items.IRON_SWORD), 1)
 *       .ticks(200).role("forge:smith")
 *       .score(b -> Stock.amount(...) < 4 ? 2 : 0);   // 不写：库存里产物少于 cap 就想做
 * }</pre>
 */
public final class Recipe {
    private final String id;
    private final Map<Res, Long> inputs = new LinkedHashMap<>();
    private final Map<Res, Long> outputs = new LinkedHashMap<>();
    private int ticks = 100;
    @Nullable
    private String role;
    private long cap = 64;
    @Nullable
    private ToDoubleFunction<BuildingInstance> score;

    private Recipe(String id) {
        this.id = id;
    }

    public static Recipe of(String id) {
        return new Recipe(id);
    }

    public Recipe in(Res res, long amount) {
        inputs.merge(res, Math.max(0, amount), Long::sum);
        return this;
    }

    public Recipe out(Res res, long amount) {
        outputs.merge(res, Math.max(0, amount), Long::sum);
        return this;
    }

    /** 做一次要多少游戏刻（原料齐了、有人在岗时才走）。 */
    public Recipe ticks(int t) {
        this.ticks = Math.max(1, t);
        return this;
    }

    /** 要这个职位至少一个人在岗才做（不写 = 不要人）。 */
    public Recipe role(String roleId) {
        this.role = roleId;
        return this;
    }

    /** 默认评分用：产物在库存里到了这么多就不想做了。 */
    public Recipe cap(long amount) {
        this.cap = Math.max(1, amount);
        return this;
    }

    /** 自定义评分：大于 0 才会被选，越大越优先。 */
    public Recipe score(ToDoubleFunction<BuildingInstance> fn) {
        this.score = fn;
        return this;
    }

    public String id() {
        return id;
    }

    public Map<Res, Long> inputs() {
        return java.util.Collections.unmodifiableMap(inputs);
    }

    public Map<Res, Long> outputs() {
        return java.util.Collections.unmodifiableMap(outputs);
    }

    public int ticks() {
        return ticks;
    }

    @Nullable
    public String role() {
        return role;
    }

    public long cap() {
        return cap;
    }

    @Nullable
    public ToDoubleFunction<BuildingInstance> scoreFn() {
        return score;
    }
}
