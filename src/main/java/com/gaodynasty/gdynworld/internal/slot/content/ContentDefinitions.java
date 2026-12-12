package com.gaodynasty.gdynworld.internal.slot.content;

import com.gaodynasty.gdynworld.api.script.After;
import com.gaodynasty.gdynworld.api.script.Around;
import com.gaodynasty.gdynworld.api.script.Before;
import com.gaodynasty.gdynworld.api.script.BlockScript;
import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.Replace;
import com.gaodynasty.gdynworld.api.script.ScriptBlock;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 收集 {@link ItemScript} / {@link BlockScript}：
 * <ul>
 *   <li>新 ID（自定义物品/方块）：通过 {@code @Override} 重写回调并占用空位池；</li>
 *   <li>已有 ID（原版/他模组物品/方块）：通过 {@code @Before}/{@code @After}/{@code @Around}/{@code @Replace} 挂接原版事件链，不占空位，允许多脚本叠加。</li>
 * </ul>
 */
final class ContentDefinitions {
    private ContentDefinitions() {}

    static void collect(Class<?> type, Map<String, ScriptItem> items, Map<String, ScriptBlock> blocks) {
        if (!ItemScript.class.isAssignableFrom(type) && !BlockScript.class.isAssignableFrom(type)) return;
        try {
            var ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object instance = ctor.newInstance();
            if (instance instanceof ItemScript script) {
                ResourceLocation key = key(script.id());
                boolean existing = BuiltInRegistries.ITEM.containsKey(key);
                if (existing) {
                    collectVanillaHooks(type, script, key.toString(), BuiltInRegistries.ITEM.get(key), null);
                    return;
                }
                ScriptItem def = ScriptItem.define(key.toString());
                script.configure(def);
                var methods = overrides(type, ItemScript.class);
                if (methods.contains("onUse")) def.onUse(script::onUse);
                if (methods.contains("onUseOn")) def.onUseOn(script::onUseOn);
                if (methods.contains("onHit")) def.onHit(script::onHit);
                if (methods.contains("onTick")) def.onTick(script::onTick);
                if (methods.contains("tooltip")) def.tooltip(script::tooltip);
                if (methods.contains("onFinish")) def.onFinish((stack, level, user) -> {
                    script.onFinish(stack, level, user);
                    return stack;
                });
                if (items.putIfAbsent(def.id(), def) != null) throw new IllegalArgumentException(def.id());
            } else if (instance instanceof BlockScript script) {
                ResourceLocation key = key(script.id());
                boolean existing = BuiltInRegistries.BLOCK.containsKey(key);
                if (existing) {
                    collectVanillaHooks(type, script, key.toString(), null, BuiltInRegistries.BLOCK.get(key));
                    return;
                }
                ScriptBlock def = ScriptBlock.define(key.toString());
                script.configure(def);
                var methods = overrides(type, BlockScript.class);
                if (methods.contains("onUse")) def.onUse(script::onUse);
                if (methods.contains("onPlace")) def.onPlace(script::onPlace);
                if (methods.contains("onBreak")) def.onBreak(script::onBreak);
                if (methods.contains("onInside")) def.onInside(script::onInside);
                if (methods.contains("onStep")) def.onStep(script::onStep);
                if (methods.contains("onRandomTick")) def.onRandomTick(script::onRandomTick);
                if (methods.contains("drops")) def.drops(state -> {
                    var drops = script.drops(state);
                    return drops != null ? drops : List.of(new ItemStack(state.getBlock()));
                });
                if (script.keepsData()) def.keepsData();
                int interval = script.tickInterval();
                if (interval > 0 && methods.contains("onTick")) def.onTick(interval, script::onTick);
                if (blocks.putIfAbsent(def.id(), def) != null) throw new IllegalArgumentException(def.id());
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException(type.getName(), e);
        }
    }

    private static void collectVanillaHooks(Class<?> type, Object instance, String id,
                                            net.minecraft.world.item.Item item,
                                            net.minecraft.world.level.block.Block block) {
        for (Method m : type.getDeclaredMethods()) {
            Before b = m.getAnnotation(Before.class);
            After a = m.getAnnotation(After.class);
            Around r = m.getAnnotation(Around.class);
            Replace p = m.getAnnotation(Replace.class);
            if (b == null && a == null && r == null && p == null) continue;
            m.setAccessible(true);
            String target;
            VanillaContentHooks.Op op;
            int priority;
            if (b != null) { target = b.value(); op = VanillaContentHooks.Op.BEFORE; priority = b.priority(); }
            else if (a != null) { target = a.value(); op = VanillaContentHooks.Op.AFTER; priority = a.priority(); }
            else if (r != null) { target = r.value(); op = VanillaContentHooks.Op.AROUND; priority = r.priority(); }
            else { target = p.value(); op = VanillaContentHooks.Op.REPLACE; priority = p.priority(); }

            VanillaContentHooks.Hook hook = new VanillaContentHooks.Hook(id, target, op, priority, instance, m);
            if (item != null) VanillaContentHooks.addItemHook(item, hook);
            else if (block != null) VanillaContentHooks.addBlockHook(block, hook);
        }
    }

    private static ResourceLocation key(String id) {
        ResourceLocation key = ResourceLocation.parse(id);
        if (id.indexOf(':') <= 0 || key.getPath().isEmpty() || id.equals("minecraft:air"))
            throw new IllegalArgumentException(id);
        return key;
    }

    static Set<String> overrides(Class<?> type, Class<?> base) throws NoSuchMethodException {
        Set<String> names = new HashSet<>();
        for (var method : base.getDeclaredMethods()) {
            String name = method.getName();
            if ((name.startsWith("on") || name.equals("drops") || name.equals("tooltip"))
                    && type.getMethod(name, method.getParameterTypes()).getDeclaringClass() != base)
                names.add(name);
        }
        return names;
    }
}
