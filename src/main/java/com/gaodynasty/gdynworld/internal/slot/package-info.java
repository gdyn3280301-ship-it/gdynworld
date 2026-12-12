/**
 * 空位池：所有「只能启动时注册、但想让脚本运行中加」的东西都放在这里，一种一个子包（{@code effect/} 是药水效果）。
 * <p>
 * 加一种新的（比如属性）：
 * <ol>
 *   <li>建子包，{@code DeferredRegister} 加 {@link com.gaodynasty.gdynworld.internal.slot.SlotPool#create} 建池子
 *       （键写成 {@code 注册表.分组}，前缀是注册名前缀），在 {@code GdynWorld} 里登记 {@code REGISTER}。</li>
 *   <li>空位类本身只是挂名，真正的内容（名字、外观、行为）按绑定的 ID 去脚本里找。</li>
 *   <li>脚本要用时 {@link com.gaodynasty.gdynworld.internal.slot.SlotAssignments#assign} 占位（存档记住），用完返回 -1 就提示 OP。</li>
 *   <li>绑定按存档在主世界加载时填好，变了发给客户端（参考 {@code effect.EffectSlots}）。</li>
 * </ol>
 * 扩容、客户端对齐服务器数量、{@code /lordera slots} 总览都是通用的，不用每种再写。
 */
package com.gaodynasty.gdynworld.internal.slot;
