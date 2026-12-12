package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.Mob;

/**
 * 有 AI 的实体的脚本：能挂在任何 {@link Mob} 上（原版、其他模组的怪、NPC）。比 {@link LivingScript} 多了 {@code Mob} 才有的回调
 * （{@code doHurtTarget}、{@code setTarget}……）。Boss、精英怪的战斗脚本写在这一层，NPC 和原版怪都能挂。
 */
public abstract class MobScript<E extends Mob> extends LivingScript<E> {
}
