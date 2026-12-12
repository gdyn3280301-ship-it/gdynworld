package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.building.BuildingInstance;
import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * 一条转换：吃什么（每次）→ 出什么（每次）、现在想做几次、怎么来怎么走、谁在哪做。取代原来分开写的需求、供给和配方，
 * 所以「为什么要原石」看得出来：因为这条转换要拿它做铁粒。脚本在 {@code processes(...)} 里往 {@link Processes} 里填。
 * <pre>{@code
 * public void processes(BuildingInstance b, Processes out) {
 *     out.add("refinery:iron")                                  // 在本建筑的工位做
 *        .in(Res.item(Items.COBBLESTONE), 4).out(Res.item(Items.IRON_NUGGET), 1)
 *        .runs(8).ticks(200).role("refinery:worker").station(Blocks.BLAST_FURNACE).work("lordera:produce");
 *     out.add("canteen:meal")                                   // 上门服务：吃一个面包补 8 饱食度
 *        .in(Res.item(Items.BREAD), 1).out(Res.stat("lordera_combat:hunger"), 8)
 *        .runs(32).serve((npc, amount) -> { ...; return given; });
 * }
 * }</pre>
 * 调度怎么读一条转换：
 * <ul>
 *   <li><b>需求</b>：每种输入缺 {@code 每次的量 × runs - 手上已有}（库存类按建筑库存 / NPC 背包算；状态、服务类没有库存，全算缺）。
 *       需求还会继承下游的急迫：要这条转换产出的东西的人越急，缺的输入也跟着急（逐层递减，最多 4 层）；</li>
 *   <li><b>供给</b>：库存类产出按建筑里现在实际有多少（预计会做出来的不算）；状态、服务、劳动类产出 = 每次的量 × 现在凑得齐的次数
 *       （{@code runs} 和库存类输入够做几次取小）；</li>
 *   <li>写了 {@link #ticks} 的是<b>在这里做</b>的生产：由建筑的 {@link Production} 挑一条做，只有正在做的那条才对外要原料。
 *       生产不读原版工作台和配方表，工位方块（{@link #station}）只是位置和外观。</li>
 * </ul>
 * {@code runs(0)} 只登记到转换图（谁能产什么、要什么），不产生需求和供给。
 */
public final class Process {
    /** 上门的服务：给这个 NPC 最多 {@code amount}，返回实际给了多少（0 表示这次没给成）。 */
    @FunctionalInterface
    public interface Service {
        long serve(GdynNpc npc, long amount);
    }

    private final String id;
    private final Map<Res, Long> inputs = new LinkedHashMap<>();
    private final Map<Res, Long> outputs = new LinkedHashMap<>();
    private long runs = 1;
    private int priority = Urgency.NORMAL.priority;
    @Nullable
    private Set<Channel> inVia, outVia;
    @Nullable
    private Service service;
    private boolean anyone;
    @Nullable
    private String work;
    private int ticks;
    @Nullable
    private String role;
    @Nullable
    private Block station;
    private long cap = 64;
    @Nullable
    private ToDoubleFunction<BuildingInstance> score;

    private Process(String id) {
        this.id = id;
    }

    /** 不经 {@link Processes} 单独建一条（比如行为树里的需求上报）。 */
    public static Process of(String id) {
        return new Process(id);
    }

    /** 每做一次吃多少（同一种写两次相加）。 */
    public Process in(Res res, long amount) {
        inputs.merge(res, Math.max(0, amount), Long::sum);
        return this;
    }

    /** 每做一次出多少。 */
    public Process out(Res res, long amount) {
        outputs.merge(res, Math.max(0, amount), Long::sum);
        return this;
    }

    /** 现在想做几次（默认 1；0 = 只登记到转换图）。 */
    public Process runs(long n) {
        runs = Math.max(0, n);
        return this;
    }

    /** 多急：越大越先。 */
    public Process priority(int p) {
        priority = p;
        return this;
    }

    public Process urgency(Urgency u) {
        priority = u.priority;
        return this;
    }

    /** 输入怎么来（默认：库存类搬运和远程，状态 / 服务类上门）。 */
    public Process via(Channel... cs) {
        inVia = cs.length == 0 ? EnumSet.noneOf(Channel.class) : EnumSet.copyOf(List.of(cs));
        return this;
    }

    /** 产出怎么给出去（默认：库存类搬运，状态 / 服务类上门，劳动 {@link Res#CONSTRUCTION} 上工）。 */
    public Process give(Channel... cs) {
        outVia = cs.length == 0 ? EnumSet.noneOf(Channel.class) : EnumSet.copyOf(List.of(cs));
        return this;
    }

    /** 上门时怎么服务（产出状态值、服务的转换必须写）。 */
    public Process serve(Service s) {
        service = s;
        return this;
    }

    /** 别的阵营也可以来用（默认只给自己这一方）。 */
    public Process toAnyone() {
        anyone = true;
        return this;
    }

    /** 任务类型（比如 {@code lordera:produce}、{@code lordera:mine}），派活打分和经验用。 */
    public Process work(String type) {
        work = type;
        return this;
    }

    /** 在这里做：做一次要多少刻（原料齐、有人在岗、工位在时才走）。写了就由建筑的 {@link Production} 执行。 */
    public Process ticks(int t) {
        ticks = Math.max(1, t);
        return this;
    }

    /** 要这个职位至少一个人在岗才做。 */
    public Process role(String roleId) {
        role = roleId;
        return this;
    }

    /** 工位：建筑范围里要有这种方块才做（只当位置和外观，不用它的原版功能）。 */
    public Process station(Block block) {
        station = block;
        return this;
    }

    /** 生产的默认评分：产物库存到了这么多就不想做了。 */
    public Process cap(long amount) {
        cap = Math.max(1, amount);
        return this;
    }

    /** 生产的自定义评分：大于 0 才会被选，越大越优先。 */
    public Process score(ToDoubleFunction<BuildingInstance> fn) {
        score = fn;
        return this;
    }

    // ---- 读 ----

    public String id() {
        return id;
    }

    public Map<Res, Long> inputs() {
        return Collections.unmodifiableMap(inputs);
    }

    public Map<Res, Long> outputs() {
        return Collections.unmodifiableMap(outputs);
    }

    public long runs() {
        return runs;
    }

    public int priority() {
        return priority;
    }

    public Urgency urgency() {
        return Urgency.of(priority);
    }

    /** 这种输入接受哪些渠道。 */
    public Set<Channel> inChannels(Res res) {
        if (inVia != null) {
            return inVia;
        }
        return res.isStock() ? EnumSet.of(Channel.HAUL, Channel.REMOTE) : EnumSet.of(Channel.VISIT);
    }

    /** 这种产出用哪些渠道给。 */
    public Set<Channel> outChannels(Res res) {
        if (outVia != null) {
            return outVia;
        }
        if (Res.CONSTRUCTION.equals(res)) {
            return EnumSet.of(Channel.WORK);
        }
        return res.isStock() ? EnumSet.of(Channel.HAUL) : EnumSet.of(Channel.VISIT);
    }

    @Nullable
    public Service service() {
        return service;
    }

    public boolean forAnyone() {
        return anyone;
    }

    @Nullable
    public String work() {
        return work;
    }

    /** 0 = 不在这里做（不归 {@link Production} 管）。 */
    public int ticks() {
        return ticks;
    }

    public boolean madeHere() {
        return ticks > 0;
    }

    @Nullable
    public String role() {
        return role;
    }

    @Nullable
    public Block station() {
        return station;
    }

    public long cap() {
        return cap;
    }

    @Nullable
    public ToDoubleFunction<BuildingInstance> scoreFn() {
        return score;
    }

    @Override
    public String toString() {
        return "Process[" + id + " " + inputs + " -> " + outputs + " x" + runs + "]";
    }
}
