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
    }

    private HookPoints() {}

    /** 登记一个推荐的修改点（同一个 ID 重复登记无妨）。 */
    public static synchronized void declare(String id, String descriptionKey) {
        POINTS.putIfAbsent(id, descriptionKey);
    }

    /** 已登记的修改点：ID → 说明的语言键。 */
    public static synchronized Map<String, String> all() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(POINTS));
    }
}
