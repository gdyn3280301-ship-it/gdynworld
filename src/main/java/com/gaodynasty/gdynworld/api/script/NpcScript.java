package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.npc.GdynNpc;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * NPC 脚本基类。用脚本法杖挂到 NPC 上（或 {@code @Script(defaultOn = true)} 自动挂到每个 NPC）。
 * <p>
 * 原版回调（受伤、死亡、每刻、拾取……）不用 {@code @Override}，直接写钩子：
 * <pre>{@code
 * @After("hurt")   boolean onHurt(GdynNpc npc, Args a, boolean result) { ...; return result; }
 * @After("tick")   void each(GdynNpc npc, Args a) { ... }
 * @Before("die")   void last(GdynNpc npc, Args a) { DamageSource s = a.get(0); ... }
 * }</pre>
 * 能挂哪些回调见 README「钩子」一节。这里只留不是原版回调的生命周期方法。
 */
public abstract class NpcScript extends ScriptBase {
    /** 脚本挂载时调用，读档或重载后也会调用。 */
    public void onAttach(GdynNpc npc) {}

    /** 脚本移除或重载，以及 NPC 卸载或入住建筑时调用。 */
    public void onDetach(GdynNpc npc) {}

    /** 这个 NPC 现在需要什么（饿了要饱食度是内置的，不用写）。调度每 2 秒问一次。 */
    public void needs(GdynNpc npc, Needs out) {}

    /**
     * 这个 NPC 能提供什么劳动（闲着时才会被问）。比如建筑工：{@code out.offer(Res.CONSTRUCTION, 1).via(Channel.WORK)}，
     * 哪座建筑坏了需要施工，调度就会派它去修。
     */
    public void provides(GdynNpc npc, Offers out) {}

    /**
     * 调度器要派一个活给这个 NPC 前问一下：接不接（默认都接）。比如卫兵不搬东西：
     * {@code return channel != Channel.HAUL;}。好几个脚本有一个说不接就不接。听令（H）的 NPC 根本不会被问。
     */
    public boolean acceptsJob(GdynNpc npc, Res res, Channel channel) {
        return true;
    }

}
