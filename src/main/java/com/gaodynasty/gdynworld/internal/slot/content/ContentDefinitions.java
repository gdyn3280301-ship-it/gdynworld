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

    static void collect(Class<?> type, Map<String, ScriptItem> items, Map<String, ScriptBlock> blocks,
                        Map<String, Set<String>> itemParts, Map<String, com.gaodynasty.gdynworld.api.script.ScriptBase> itemScripts,
                        Map<String, Map<String, java.util.function.BiConsumer<net.minecraft.server.level.ServerPlayer, ItemStack>>> actions) {
        if (!ItemScript.class.isAssignableFrom(type) && !BlockScript.class.isAssignableFrom(type)) return;
        try {
            var ctor = type.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object instance = ctor.newInstance();
            Set<String> partIds = new java.util.LinkedHashSet<>();   // 组件：接上脚本，读组件 ID（继承链上的 @Part 也算）
            var parts = com.gaodynasty.gdynworld.internal.script.ScriptInherit.bindParts(type, (com.gaodynasty.gdynworld.api.script.ScriptBase) instance, partIds);
            if (instance instanceof ItemScript script) {
                ResourceLocation key = key(script.id());
                boolean existing = BuiltInRegistries.ITEM.containsKey(key);
                for (var ref : parts) {
                    if (ref.of(script) instanceof com.gaodynasty.gdynworld.api.inventory.GridFootprint footprint)
                        com.gaodynasty.gdynworld.internal.inventory.BackpackGrid.describe(partIds, footprint);
                }
                itemParts.put(key.toString(), Set.copyOf(partIds));
                itemScripts.put(key.toString(), script);
                var mine = actions(type, script);
                if (!mine.isEmpty()) actions.put(key.toString(), mine);
                if (existing) {
                    collectVanillaHooks(type, script, key.toString(), BuiltInRegistries.ITEM.get(key), null);
                    for (var part : com.gaodynasty.gdynworld.internal.script.ScriptInherit.parts(type)) {   // 组件里的钩子也挂
                        collectVanillaHooks(part.type(), part.of(script), key.toString(), BuiltInRegistries.ITEM.get(key), null);
                    }
                    return;
                }
                ScriptItem def = ScriptItem.define(key.toString());
                def.useFirst(script.useFirst());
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
                    for (var part : com.gaodynasty.gdynworld.internal.script.ScriptInherit.parts(type)) {
                        collectVanillaHooks(part.type(), part.of(script), key.toString(), null, BuiltInRegistries.BLOCK.get(key));
                    }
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

    /** 物品脚本和它的组件里的 {@code @Action} 方法（脚本自己的同名动作优先）。 */
    private static Map<String, java.util.function.BiConsumer<net.minecraft.server.level.ServerPlayer, ItemStack>> actions(Class<?> type, ItemScript script) {
        Map<String, java.util.function.BiConsumer<net.minecraft.server.level.ServerPlayer, ItemStack>> out = new java.util.LinkedHashMap<>();
        java.util.List<Object[]> sources = new java.util.ArrayList<>();
        sources.add(new Object[] {type, script});
        var parts = com.gaodynasty.gdynworld.internal.script.ScriptInherit.parts(type);
        for (var part : parts) sources.add(new Object[] {part.type(), part.of(script)});
        java.util.Map<String, String> from = new java.util.HashMap<>();   // 动作名 → 哪个组件给的（脚本自己的是空串）
        for (int i = 0; i < sources.size(); i++) {
            Object[] src = sources.get(i);
            String owner = i == 0 ? "" : parts.get(i - 1).name();
            for (Method m : com.gaodynasty.gdynworld.internal.script.ScriptInherit.methods((Class<?>) src[0],
                    mm -> mm.isAnnotationPresent(com.gaodynasty.gdynworld.api.script.Action.class))) {
                var p = m.getParameterTypes();
                if (p.length != 2 || !p[0].isAssignableFrom(net.minecraft.server.level.ServerPlayer.class) || p[1] != ItemStack.class) {
                    throw new IllegalArgumentException("@Action method " + m.getName() + " must take (ServerPlayer, ItemStack)");
                }
                String name = m.getAnnotation(com.gaodynasty.gdynworld.api.script.Action.class).value();
                String first = from.putIfAbsent(name, owner);
                if (first != null) {
                    if (first.isEmpty() || owner.startsWith(first + ".")) continue;   // 外层（脚本自己、外层组件）写的同名动作盖过里层的：这就是覆写
                    throw new IllegalArgumentException("@Action(\"" + name + "\") is in both components " + first + " and " + owner
                            + " of " + type.getSimpleName() + ": write @Action(\"" + name + "\") on the script (or an outer component) to pick one");
                }
                m.setAccessible(true);
                Object target = src[1];
                out.put(name, (player, stack) -> {
                    try {
                        m.invoke(target, player, stack);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause() instanceof RuntimeException re ? re : new RuntimeException(e.getCause());
                    } catch (IllegalAccessException e) {
                        throw new RuntimeException(e);
                    }
                });
            }
        }
        return out;
    }

    private static void collectVanillaHooks(Class<?> type, Object instance, String id,
                                            net.minecraft.world.item.Item item,
                                            net.minecraft.world.level.block.Block block) {
        for (Method m : com.gaodynasty.gdynworld.internal.script.ScriptInherit.methods(type, mm -> mm.isAnnotationPresent(Before.class)
                || mm.isAnnotationPresent(After.class) || mm.isAnnotationPresent(Around.class) || mm.isAnnotationPresent(Replace.class))) {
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
