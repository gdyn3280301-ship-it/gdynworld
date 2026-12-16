package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.api.script.ArmorMaterialScript;
import com.gaodynasty.gdynworld.api.script.AttributeScript;
import com.gaodynasty.gdynworld.api.script.DamageTypeScript;
import com.gaodynasty.gdynworld.api.script.EnchantScript;
import com.gaodynasty.gdynworld.api.script.FluidScript;
import com.gaodynasty.gdynworld.api.script.PotionScript;
import com.gaodynasty.gdynworld.api.script.ScriptArmor;
import com.gaodynasty.gdynworld.api.script.ScriptAttribute;
import com.gaodynasty.gdynworld.api.script.ScriptDamage;
import com.gaodynasty.gdynworld.api.script.ScriptEnchant;
import com.gaodynasty.gdynworld.api.script.ScriptFluid;
import com.gaodynasty.gdynworld.api.script.ScriptPotion;
import com.gaodynasty.gdynworld.api.script.ScriptSounds;
import com.gaodynasty.gdynworld.api.script.ScriptStats;
import com.gaodynasty.gdynworld.api.script.ScriptTabs;
import com.gaodynasty.gdynworld.api.script.SoundScript;
import com.gaodynasty.gdynworld.api.script.StatScript;
import com.gaodynasty.gdynworld.api.script.TabScript;
import com.gaodynasty.gdynworld.internal.slot.AdditionalSlots;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Modifier;
import java.util.Map;

/** Standalone definitions use the same collectors and lifetime as static handles. */
public final class StandaloneContent {
    private StandaloneContent() {}

    private static boolean additional(Class<?> type) {
        return FluidScript.class.isAssignableFrom(type)
                || ArmorMaterialScript.class.isAssignableFrom(type)
                || AttributeScript.class.isAssignableFrom(type)
                || PotionScript.class.isAssignableFrom(type)
                || TabScript.class.isAssignableFrom(type)
                || SoundScript.class.isAssignableFrom(type)
                || StatScript.class.isAssignableFrom(type);
    }

    private static boolean data(Class<?> type) {
        return EnchantScript.class.isAssignableFrom(type) || DamageTypeScript.class.isAssignableFrom(type);
    }

    public static boolean supports(Class<?> type) {
        return additional(type) || data(type);
    }

    private static boolean concrete(Class<?> type) {
        return type.getEnclosingClass() == null && !Modifier.isAbstract(type.getModifiers());
    }

    private static Object instantiate(Class<?> type) throws ReflectiveOperationException {
        var constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        Object script = constructor.newInstance();
        // 组件：接上脚本、定参数存档键，脚本自己的回调里直接用组件的方法（比如附魔脚本放一个「吸血」组件，onDeal 里调它）
        com.gaodynasty.gdynworld.internal.script.ScriptInherit.bindParts(type, (com.gaodynasty.gdynworld.api.script.ScriptBase) script, new java.util.HashSet<>());
        return script;
    }

    public static @Nullable AdditionalSlots.Definition definition(Class<?> type) {
        if (!concrete(type) || !additional(type)) return null;
        try {
            return switch (instantiate(type)) {
                case FluidScript script -> {
                    var def = ScriptFluid.define(script.id());
                    script.configure(def);
                    var callbacks = ContentDefinitions.overrides(type, FluidScript.class);
                    if (callbacks.contains("onInside")) def.onInside(script::onInside);
                    if (callbacks.contains("onTick")) {
                        int interval = script.tickInterval();
                        if (interval > 0) def.onTick(interval, script::onTick);
                    }
                    yield def;
                }
                case ArmorMaterialScript script -> {
                    var def = ScriptArmor.material(script.id());
                    script.configure(def);
                    yield def;
                }
                case AttributeScript script -> {
                    var def = ScriptAttribute.define(script.id(), script.defaultValue());
                    script.configure(def);
                    yield def;
                }
                case PotionScript script -> {
                    var def = ScriptPotion.define(script.id());
                    script.configure(def);
                    yield def;
                }
                case TabScript script -> {
                    var def = ScriptTabs.define(script.id());
                    script.configure(def);
                    yield def;
                }
                case SoundScript script -> {
                    var def = ScriptSounds.define(script.id(), script.source());
                    script.configure(def);
                    yield def;
                }
                case StatScript script -> {
                    var def = ScriptStats.define(script.id());
                    script.configure(def);
                    yield def;
                }
                default -> throw new AssertionError(type);
            };
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException(type.getName(), e);
        }
    }

    public static void collectData(Class<?> type, Map<String, ScriptEnchant> enchants, Map<String, ScriptDamage> damages) {
        if (!concrete(type) || !data(type)) return;
        try {
            Object instance = instantiate(type);
            if (instance instanceof EnchantScript script) {
                var def = ScriptEnchant.define(AdditionalSlots.requireId(script.id()));
                script.configure(def);
                var callbacks = ContentDefinitions.overrides(type, EnchantScript.class);
                if (callbacks.contains("onDeal")) def.onDeal(script::onDeal);
                if (callbacks.contains("onDamaged")) def.onDamaged(script::onDamaged);
                if (callbacks.contains("onMine")) def.onMine(script::onMine);
                enchants.putIfAbsent(def.id(), def);
            } else if (instance instanceof DamageTypeScript script) {
                var def = ScriptDamage.define(AdditionalSlots.requireId(script.id()));
                script.configure(def);
                damages.putIfAbsent(def.id(), def);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException(type.getName(), e);
        }
    }
}
