package com.gaodynasty.gdynworld.internal.slot;

import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * {@code /lordera give} 能给的东西：每种脚本内容（物品、方块、药水……）登记一个来源，按 ID 换成一堆物品。
 * 新的空位种类在自己的类里 {@code static { Givables.register("potion", ScriptPotions::ids, ScriptPotions::stackOf); }}。
 */
public final class Givables {
    private record Source(Supplier<? extends Iterable<String>> ids, Function<String, ItemStack> stack) {}

    private static final Map<String, Source> SOURCES = new LinkedHashMap<>();

    private Givables() {}

    /** 登记一种：现在有哪些 ID、按 ID 拿一个（没有返回空物品）。 */
    public static synchronized void register(String kind, Supplier<? extends Iterable<String>> ids, Function<String, ItemStack> stack) {
        SOURCES.put(kind, new Source(ids, stack));
    }

    /** 所有已登记的可给予种类名。 */
    public static synchronized List<String> kinds() {
        return List.copyOf(SOURCES.keySet());
    }

    /** 按种类分组返回全部可给予 ID（每组已排序）。 */
    public static synchronized Map<String, List<String>> idsByKind() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (var e : SOURCES.entrySet()) {
            List<String> list = new ArrayList<>();
            for (String id : e.getValue().ids().get()) {
                list.add(id);
            }
            list.sort(null);
            out.put(e.getKey(), list);
        }
        return out;
    }

    /** 所有能给的 ID（补全用）；不同种类重名时 {@code 种类/ID} 也认。 */
    public static synchronized List<String> ids() {
        List<String> out = new ArrayList<>();
        for (var e : SOURCES.entrySet()) {
            for (String id : e.getValue().ids().get()) {
                out.add(id);
            }
        }
        out.sort(null);
        return out;
    }

    /** 按 ID 拿一个；写成 {@code 种类/ID} 时只在那一种里找。没有返回 null。 */
    @Nullable
    public static synchronized ItemStack stackOf(String id) {
        int slash = id.indexOf('/');
        if (slash > 0 && id.indexOf(':') > slash) {
            Source s = SOURCES.get(id.substring(0, slash));
            if (s != null) {
                ItemStack st = s.stack().apply(id.substring(slash + 1));
                return st.isEmpty() ? null : st;
            }
        }
        for (Source s : SOURCES.values()) {
            ItemStack st = s.stack().apply(id);
            if (!st.isEmpty()) {
                return st;
            }
        }
        return null;
    }
}
