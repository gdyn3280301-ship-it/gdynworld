package com.gaodynasty.gdynworld.api.script;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 推荐的修改点（「修改钩子」）：在逻辑里留一个空壳标识，告诉别人「最好在这里改」。
 * <p>
 * 编译期改写本来哪里都能改，但改到别人代码的中间容易让人看不懂。留了修改点的地方，改写方只要对着这个 ID 写：
 * <ul>
 *   <li>行为树节点：核心或脚本用 {@code Nodes.id("ID", 节点)} 包一层，改写方写 {@code @Around("tree:ID")}，拿到原节点、返回新节点；</li>
 *   <li>脚本里的一步：{@code Step.mark("ID", 值)}，改写方写 {@code @Before / @After / @Around(... at = @At(step = "ID"))}。</li>
 * </ul>
 * 没人改的时候这些标识什么都不做（行为树节点按编号查一次空链，步骤直接返回值）。
 * 在这里登记一下 ID 和说明（语言键），方便别人查有哪些推荐的修改点。
 * <pre>{@code
 * HookPoints.declare("lordera:combat/utility", "hook.lordera.combat_utility");
 * }</pre>
 */
public final class HookPoints {
    private static final Map<String, String> POINTS = new LinkedHashMap<>();

    static {
        // 核心留的修改点
        declare("lordera:combat/utility", "hook.gdynworld.combat_utility");   // 战斗选招（UtilitySelector）：加候选、强制选招
        declare("lordera:move/path", "hook.gdynworld.move_path");             // 移动命令的寻路节点：包装、换走法
        declare("lordera:tree/edit", "hook.gdynworld.tree_edit");             // 往行为树根下面加、撤、挪节点（仲裁）：改入队方式、拒绝
        declare("lordera:dispatch/policy", "hook.gdynworld.dispatch_policy");
        declare("lordera:body/hurt", "hook.gdynworld.body_hurt");               // 打中多体节 NPC 的某一节：改伤害、取消（PartHit）
        declare("lordera:combat/lifesteal", "hook.gdynworld.combat_lifesteal");   // 吸血结算（Lifesteal.Heal）：倍率、取消、溢出转吸收
        declare("lordera:decide/score", "hook.gdynworld.decide_score");         // NPC 要不要做一件事（Consider）：乘倍率、否决
        declare("lordera:economy/transfer", "hook.gdynworld.economy_transfer"); // 物资换持有者（Holdings.Transfer）：改数量、否决
        declare("lordera:property/access", "hook.gdynworld.property_access");   // 对私宅入住、存取、搬运（Properties.Access）：放行、拒绝
        declare("lordera:script/mount", "hook.gdynworld.script_mount");         // 动态挂 / 摘脚本（仲裁）：拒绝、改时长；内置抵消 // 自动调度每一轮的策略（DispatchPolicy）：过滤、打分、渠道顺序、自己处理
    }

    private HookPoints() {}

    /** 登记一个推荐的修改点（同一个 ID 重复登记无妨）。 */
    public static synchronized void declare(String id, String descriptionKey) {
        POINTS.putIfAbsent(id, descriptionKey);
    }

    /**
     * 跑一个维度范围的修改点：维度脚本和规则脚本里 {@code @Around("tree:ID")} 的改写方拿到 {@code value}、返回新的
     * （方法签名 {@code T 名字(ServerLevel level, Orig<T> orig)}）。没人改返回原对象。调度器脚本这样把自己的策略交出去。
     */
    @SuppressWarnings("unchecked")
    public static <T> T wrap(net.minecraft.server.level.ServerLevel level, String id, T value) {
        Object out = com.gaodynasty.gdynworld.internal.script.ScriptRuntime.wrapLevelTree(level, SLOTS.computeIfAbsent(id,
                com.gaodynasty.gdynworld.internal.script.ScriptRuntime::treeSlot), value);
        return value.getClass().isInstance(out) ? (T) out : value;
    }

    private static final Map<String, Integer> SLOTS = new java.util.concurrent.ConcurrentHashMap<>();

    /** 已登记的修改点：ID → 说明的语言键。 */
    public static synchronized Map<String, String> all() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(POINTS));
    }
}
