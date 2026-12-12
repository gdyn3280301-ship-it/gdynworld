package com.gaodynasty.gdynworld.internal.slot.effect;

import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FastColor;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import org.jetbrains.annotations.Nullable;

import java.util.function.Function;

/**
 * 一个效果空位：真正的原版药水效果（效果栏、{@code /effect clear}、牛奶、药水箭都照原版），本身什么都不做，只是挂名。
 * 绑定了脚本 ID 的空位，效果开始时挂上那个脚本、结束时摘掉（{@code ScriptEffects}，由 {@code LivingEntityMixin} 在原版加上、刷新、移除处调）；名字、颜色、图标按绑定的脚本显示。
 * 两端各自填绑定（服务端按存档，客户端按同步），单人游戏两端是同一个对象、填的值一样。
 */
public final class SlotEffect extends MobEffect {
    /** 名字：服务端是脚本 ID，客户端换成脚本语言表里的名字。 */
    public static volatile Function<String, Component> namer = Component::literal;

    public final EffectSlots.Pool pool;
    public final int index;
    @Nullable volatile String boundId;
    @Nullable volatile String boundName;
    volatile int boundColor;
    volatile String boundIcon = "";

    SlotEffect(EffectSlots.Pool pool, int index) {
        super(pool.category, pool.color);
        this.pool = pool;
        this.index = index;
    }

    /** 绑定的脚本 ID（没绑是 null）。 */
    @Nullable
    public String boundId() {
        return boundId;
    }

    /** 图标：物品 ID、贴图 ID（内置或外置 {@code server:...}），空字符串画色块。 */
    public String icon() {
        return boundIcon;
    }

    void bind(@Nullable String id, @Nullable String name, int color, String icon) {
        boundId = id;
        boundName = name;
        boundColor = color;
        boundIcon = icon == null ? "" : icon;
    }

    @Override
    public Component getDisplayName() {
        String name = boundName;
        return name != null ? namer.apply(name) : Component.translatable("effect.gdynworld.slot", pool.label(), index);
    }

    @Override
    public int getColor() {
        return boundColor != 0 ? boundColor : pool.color;
    }

    @Override
    public ParticleOptions createParticleOptions(MobEffectInstance effect) {
        return ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, FastColor.ARGB32.opaque(getColor()));
    }

    @Override
    public void fillEffectCures(java.util.Set<net.neoforged.neoforge.common.EffectCure> cures, MobEffectInstance effectInstance) {
        super.fillEffectCures(cures, effectInstance);
        String id = boundId;
        if (id != null && !com.gaodynasty.gdynworld.internal.script.ScriptEffects.isCurable(id)) {
            cures.remove(net.neoforged.neoforge.common.EffectCures.MILK);
        }
    }
}
