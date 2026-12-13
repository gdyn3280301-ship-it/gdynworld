package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerPlayer;

/**
 * 玩家脚本：只挂玩家（{@link LivingScript} 下面和 {@link MobScript} 平级）。通用效果写成 {@link LivingScript}，玩家也能挂。默认启用的（{@code @Script(defaultOn = true)}）每个玩家都有。
 * <ul>
 *   <li>{@link #onAttach} / {@link #onDetach}：玩家进服、退出（死亡重生会重新挂一次）时；</li>
 *   <li>{@code @Update(interval = …)} 的方法参数是 {@link ServerPlayer}；</li>
 *   <li>{@code @Effect} 就是这个玩家自己的技能：不在控制模式时按技能键（默认 Alt + 1～6，反引号切页）或侧键（鼠标 5）打开的技能界面放，
 *       目标是准星指着的实体或方块，执行者是玩家（{@code target.actor(ServerPlayer.class)}）。</li>
 *   <li>{@code task} 返回 null 是马上生效；返回 {@code Behavior<ServerPlayer>} 就交给玩家自己的执行器跑（和 NPC 一样的行为树，
 *       成功结束才扣消耗、进冷却）。占着腿时玩家的键盘移动断掉，{@link Go} 的移动节点用 NPC 的寻路带着玩家走；
 *       占着手时不能挖、放、攻击、用物品。见 {@link Orders}。</li>
 * </ul>
 * 挂载列表和参数存在玩家身上。OP 在控制模式里选中玩家按 Q+J 编辑。
 */
public abstract class PlayerScript extends LivingScript<ServerPlayer> {
    /** 此挂载启用时显示的模型 ID（命名空间:路径），由客户端 ClientPlayerModels.register 提供画法。空串表示无模型。 */
    public String bodyModel() { return ""; }
}
