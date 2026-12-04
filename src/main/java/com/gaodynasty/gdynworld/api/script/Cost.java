package com.gaodynasty.gdynworld.api.script;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * 技能的一项消耗，三种来源选一个：
 * <ul>
 *   <li>{@code column}：发动的 NPC 的数据列（比如战斗附属注册的法力 {@code lordera_combat:mana}）；</li>
 *   <li>{@code item}：发动者的物品（NPC 从背包，建筑从仓储），物品 ID；</li>
 *   <li>{@code stock}：发动的建筑的库存（{@code Res} 的写法：{@code item:minecraft:coal}、{@code fluid:...}、{@code custom:Mine:ore}……）。</li>
 * </ul>
 * 所有消耗都够才能放，生效时一起扣（不会只扣一部分）；按岗位派执行者时只扣执行者个人的。
 * <pre>{@code
 * @Effect(cooldown = 200, costs = { @Cost(column = "lordera_combat:mana", amount = 30), @Cost(item = "minecraft:fire_charge", amount = 1) })
 * }</pre>
 */
@Retention(RetentionPolicy.RUNTIME)
public @interface Cost {
    /** 数据列 ID（{@link NpcData#floatColumn} / {@link NpcData#intColumn} 注册的）。 */
    String column() default "";

    /** 物品 ID（发动者自己的背包 / 仓储）。 */
    String item() default "";

    /** 建筑库存（{@link Res#parse} 的写法）。 */
    String stock() default "";

    double amount();
}
