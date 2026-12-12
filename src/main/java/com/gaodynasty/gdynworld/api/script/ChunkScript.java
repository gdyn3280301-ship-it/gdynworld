package com.gaodynasty.gdynworld.api.script;

/**
 * 区块脚本：挂在区块上的脚本（和 NPC 脚本、建筑脚本平级，独立的一种）。默认启用的（{@code @Script(defaultOn = true)}）每个区块都有一份。
 * <ul>
 *   <li>{@link #onLoad} / {@link #onUnload}：区块加载、卸载（写了这两个或者 {@code @Update(ChunkArea)} 的，区块一加载就挂上）；</li>
 *   <li>{@link #onWake}：区块里有动静时被叫醒（NPC 受伤、锁定新目标，或者脚本 {@code Chunks.wake}），同一个区块最多每秒一次。
 *       只写了这个的脚本，区块第一次被叫醒时才挂上，平时不占东西；</li>
 *   <li>{@code @Update(interval = …)} 的方法参数是 {@link ChunkArea}，按逻辑 LOD 降频。</li>
 * </ul>
 * 区块脚本和上层调度者（{@link Coordinator}）没有绑定关系：想在区块有动静时开一场跨区块的战斗，就在 {@link #onWake} 里开（见内置 {@code core:BasicBattle}）。
 */
public abstract class ChunkScript extends ScriptBase {
    public void onLoad(ChunkArea chunk) {}

    public void onUnload(ChunkArea chunk) {}

    public void onWake(ChunkArea chunk) {}
}
