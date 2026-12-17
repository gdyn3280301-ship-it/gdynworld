package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.script.ScriptEffects;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.entity.LivingEntity;

/**
 * 效果脚本：一个限时状态（流血、冰冻、狂暴……）。挂上它的是一个真正的原版药水效果，效果栏有图标和剩余时间，
 * {@code /effect clear}、牛奶、驱散都能清掉；原版效果只是个壳，做什么全写在这里。
 * <pre>{@code
 * @Script(tags = "debuff")   // 进减益池：药水提示是红色，算「坏效果」
 * public class Bleed extends EffectScript<LivingEntity> {
 *     @Override public int color() { return 0xAA0000; }
 *     @Override public String icon() { return "minecraft:redstone"; }   // 物品 ID，或者贴图 ID（外置放 gdynworld/packs/local/assets/ 下，写 包ID:路径）
 *
 *     @Override public void onStart(LivingEntity e, MobEffectInstance effect) { ... }
 *     @Update(interval = 20) public void bleed(LivingEntity e) { e.hurt(e.damageSources().magic(), 1); }
 *     @Override public void onEnd(LivingEntity e, MobEffectInstance effect, boolean expired) { ... }
 * }
 * // 施加：var effect = EffectScript.of(target.level(), "local:combat/Bleed", 100);
 * // if (effect != null) target.addEffect(effect, caster);
 * }</pre>
 * 计时归原版效果：脚本自己不计时，效果开始时挂上、结束时摘掉（原版所有移除方式都算）。
 * <p>
 * 进哪个池子看 {@code @Script(tags)}：{@code debuff} 及下级（如 {@code control}）是减益，{@code buff} 是增益，其余中性。
 * 原版效果的好坏注册时就定了，所以改了标签以后已经占的位不变，新世界才按新标签。
 */
public abstract class EffectScript<E extends LivingEntity> extends LivingScript<E> {
    /** 获取脚本效果的原版注册项，首次调用会分配一个空位。 */
    @Nullable
    public static Holder<MobEffect> holder(MinecraftServer server, String scriptId) {
        var slot = ScriptEffects.claim(server, scriptId);
        return slot == null ? null : slot.pool.holder(slot.index);
    }

    @Nullable
    public static Holder<MobEffect> holder(Level level, String scriptId) {
        var server = level.getServer();
        return level.isClientSide || server == null ? null : holder(server, scriptId);
    }

    @Nullable
    public static MobEffectInstance of(Level level, String scriptId, int ticks, int amplifier) {
        var effect = holder(level, scriptId);
        return effect == null ? null : new MobEffectInstance(effect, ticks, amplifier);
    }

    @Nullable
    public static MobEffectInstance of(Level level, String scriptId, int ticks) {
        return of(level, scriptId, ticks, 0);
    }

    /** 查询实体当前的效果，未获得该效果时返回 null。 */
    @Nullable
    public static MobEffectInstance get(LivingEntity entity, String scriptId) {
        return ScriptEffects.instance(entity, scriptId);
    }

    /** 效果栏和粒子的颜色（0 = 池子的默认色）。脚本加载时读一次。 */
    public int color() {
        return 0;
    }

    /** 图标：物品 ID、贴图 ID（内置 {@code minecraft:textures/mob_effect/poison.png}，外置 {@code local:路径}），空的画色块。 */
    public String icon() {
        return "";
    }

    /** 能否被牛奶等原版治愈方式清除（默认 true；Boss 特殊诅咒可重写返回 false）。 */
    public boolean curable() {
        return true;
    }

    /** 第一次加上（{@code onAttach} 之后）。 */
    public void onStart(E entity, MobEffectInstance effect) {}

    /** 已经有了又施加、而且原版换成了新的（等级更高或同级更久；原版不换就不调）。 */
    public void onRefresh(E entity, MobEffectInstance effect) {}

    /** 结束（{@code onDetach} 之前）：{@code expired} 是到期，否则是被清掉、驱散、喝牛奶。 */
    public void onEnd(E entity, MobEffectInstance effect, boolean expired) {}
}
