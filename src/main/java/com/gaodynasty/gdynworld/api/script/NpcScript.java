package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * NPC 脚本基类：只挂 NPC，写 NPC 独有的玩法（背包、建筑、调度、命令）。用脚本法杖挂到 NPC 上（或 {@code @Script(defaultOn = true)} 自动挂到每个 NPC）。
 * 只用到通用回调的效果写成 {@link MobScript} / {@link LivingScript}，原版生物和玩家也能挂。
 * <p>
 * 原版回调（受伤、死亡、每刻、拾取……）不用 {@code @Override}，直接写钩子：
 * <pre>{@code
 * @After("hurt")   boolean onHurt(GdynNpc npc, Args a, boolean result) { ...; return result; }
 * @After("tick")   void each(GdynNpc npc, Args a) { ... }
 * @Before("die")   void last(GdynNpc npc, Args a) { DamageSource s = a.get(0); ... }
 * }</pre>
 * 能挂哪些回调见 README「钩子」一节。这里只留不是原版回调的生命周期方法。
 */
public abstract class NpcScript extends MobScript<GdynNpc> {

    /**
     * 这个 NPC 的转换：要什么（比如累了要休息服务：{@code out.add("rest").in(Res.service("rest"), 1)}）、
     * 能出什么劳动（建筑工：{@code out.add("build").out(Res.CONSTRUCTION, 1)}，哪座建筑坏了调度就派它去修）。
     */
    public void processes(GdynNpc npc, Processes out) {}

    /**
     * 调度器要派一个活给这个 NPC 前问一下：接不接（默认都接）。比如卫兵不搬东西：
     * {@code return channel != Channel.HAUL;}。好几个脚本有一个说不接就不接。听令（H）的 NPC 根本不会被问。
     */
    public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) {
        return true;
    }

}
