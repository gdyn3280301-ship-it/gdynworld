package com.gaodynasty.gdynworld.api.script;

import net.minecraft.world.entity.LivingEntity;

/**
 * 最通用的实体脚本：能挂在任何 {@link LivingEntity} 上，玩家、原版和其他模组的生物、NPC 都行。脚本分层照原版的继承：
 * <pre>
 * LivingScript&lt;E&gt;      任何 LivingEntity（玩家、所有怪、NPC）
 *  ├── PlayerScript      只挂玩家
 *  └── MobScript&lt;E&gt;     任何 Mob（恶魂、史莱姆、僵尸、其他模组的怪、NPC……）
 *       └── NpcScript    只挂 NPC（背包、建筑、调度、命令）
 * </pre>
 * 写在哪一层就能挂到那一层及以下的实体上：瘟疫、闪电这类效果写一份 {@code LivingScript<LivingEntity>}，挂给僵尸、玩家、NPC 都生效；
 * 要多做一点的地方自己判断 {@code if (e instanceof GdynNpc npc) {...}}。
 * <p>
 * 原版回调照样写钩子（{@code @Before("hurt")}、{@code @After("die")}……），第一个参数是实体。能挂哪些回调按层：
 * 这一层的实体都有的回调才能用（见 README「钩子」），写了这一层没有的挂载时报错。
 * <p>
 * 默认启用（{@code @Script(defaultOn = true)}）只对 NPC 生效（玩家脚本对玩家生效），不会自动挂到原版生物身上。
 */
public abstract class LivingScript<E extends LivingEntity> extends ScriptBase {
    /** 实例启用期间的常驻附加模型。实体重建挂载时重新求值。 */
    public java.util.List<ScriptModel> models() { return java.util.List.of(); }

    /** 脚本挂上时调用，读档、重载、实体重新进世界后也会调用。 */
    public void onAttach(E entity) {}

    /** 脚本摘掉、重载、实体离开世界（卸载、死亡、换维度、NPC 入住建筑）时调用。 */
    public void onDetach(E entity) {}

    /**
     * 有预告要打到自己（在范围里，或者自己就是目标）：刚预告时、预告挪动或改时间时各调一次（{@link Intents}）。
     * 想在快落地时做点什么就 {@code intent.react(self, 提前几刻, () -> ...)}（同一个预告再约是替换，所以多调几次没关系）。
     * 只有写了这个方法的脚本才会被通知；没人写时预告根本不找人。
     */
    public void onThreat(E self, Intent intent) {}

    /** 自己打出的一下（原版结算前，{@link Damage}）：改伤害、加减语义标签（比如近战都带 {@code lifesteal}）、取消。 */
    public void onDeal(E self, Hit hit) {}

    /** 自己挨的一下（原版结算前，在攻击者的 {@link #onDeal} 之后）：减伤、免疫某种语义、取消。 */
    public void onDamaged(E self, Hit hit) {}
}
