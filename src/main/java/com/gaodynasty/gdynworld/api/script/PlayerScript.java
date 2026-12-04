package com.gaodynasty.gdynworld.api.script;

import net.minecraft.server.level.ServerPlayer;

/**
 * 玩家脚本：挂在玩家身上（和 NPC 脚本平级）。默认启用的（{@code @Script(defaultOn = true)}）每个玩家都有。
 * <ul>
 *   <li>{@link #onAttach} / {@link #onDetach}：玩家进服、退出（死亡重生会重新挂一次）时；</li>
 *   <li>{@code @Update(interval = …)} 的方法参数是 {@link ServerPlayer}；</li>
 *   <li>{@code @Effect} 就是这个玩家自己的技能：不在控制模式时按技能键（默认 Z X C V）放，目标是准星指着的实体或方块，
 *       执行者是玩家（{@code target.actor(ServerPlayer.class)}）。玩家不能执行要做一会儿的任务，技能写成马上生效的。</li>
 * </ul>
 * 挂载列表和参数存在玩家身上。OP 在控制模式里选中玩家按 Q+J 编辑。
 */
public abstract class PlayerScript extends ScriptBase {
    public void onAttach(ServerPlayer player) {}

    public void onDetach(ServerPlayer player) {}
}
