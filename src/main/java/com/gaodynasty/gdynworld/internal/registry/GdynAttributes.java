package com.gaodynasty.gdynworld.internal.registry;

import com.gaodynasty.gdynworld.GdynWorld;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 作为真正的 原版属性，它们可以被任何 {@code AttributeModifier}:物品，效果，其他 mods,或 {@code /attribute}所改变。
 */
public final class GdynAttributes {
    public static final DeferredRegister<Attribute> REGISTER = DeferredRegister.create(Registries.ATTRIBUTE, GdynWorld.MOD_ID);

    /** 背包槽数 NPC有。 背包 grows/shrinks当此变化时会活下来。 */
    public static final DeferredHolder<Attribute, Attribute> BACKPACK_SLOTS = REGISTER.register("backpack_slots",
            () -> new RangedAttribute("attribute.name." + GdynWorld.MOD_ID + ".backpack_slots", 9.0, 0.0, 54.0)
                    .setSyncable(true));

    /** 装备磨损倍率（盔甲、盾牌、武器、工具每次磨损乘它；天赋、物品、药效可以改）。小数部分按概率多扣一点。 */
    public static final DeferredHolder<Attribute, Attribute> WEAR_MULTIPLIER = REGISTER.register("wear_multiplier",
            () -> new RangedAttribute("attribute.name." + GdynWorld.MOD_ID + ".wear_multiplier", 1.0, 0.0, 16.0));

    /**
     * 质量（自定义质量单位，默认 1）。物理框架算 {@code Δv = F / m}、冲量 {@code Δv = J / m} 时读它，
     * 重力加速度不除质量。装备、药水、负重脚本用属性修饰改，不要覆盖基础值。所有活体都有（见 {@link #addToEntities}）。
     */
    public static final DeferredHolder<Attribute, Attribute> MASS = REGISTER.register("mass",
            () -> new RangedAttribute("attribute.name." + GdynWorld.MOD_ID + ".mass", 1.0, 0.001, 1_000_000.0)
                    .setSyncable(true));

    /** 给所有活体类型加上 {@link #MASS}。 */
    public static void addToEntities(net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent event) {
        for (var type : event.getTypes()) {
            if (!event.has(type, MASS)) event.add(type, MASS);
        }
    }

    private GdynAttributes() {}
}
