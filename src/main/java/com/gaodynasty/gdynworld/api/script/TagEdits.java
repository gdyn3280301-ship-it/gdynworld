package com.gaodynasty.gdynworld.api.script;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 改标签（{@code RuleScript.tags}）：给物品、方块、实体类型、生物群系……任何注册表的标签加减条目。每次数据包加载完、脚本重载后
 * 从数据包原来的标签重新算，绑回原版注册表并发给所有玩家；用到这些标签的配方、掉落、原版逻辑和别的模组马上按新的算。
 * <pre>{@code
 * @Override public void tags(TagEdits t) {
 *     t.items("c:foods", Items.ROTTEN_FLESH);                  // 物品标签，简写
 *     t.add(Registries.BLOCK, "minecraft:mineable/pickaxe", "mypack:some_block");
 *     t.add(Registries.ITEM, "mypack:weapons", "#minecraft:swords", "#minecraft:axes");   // 把别的标签整个并进来
 *     t.remove(Registries.ITEM, "c:foods", Items.POISONOUS_POTATO);
 *     t.clear(Registries.ENTITY_TYPE, "minecraft:skeletons");
 * }
 * }</pre>
 * 条目可以写对象本身（物品、方块……）、ID 字符串、{@code #标签}（按这次改动前的内容展开）。按脚本顺序执行。
 */
public final class TagEdits {
    /** 一条改动。 */
    public record Op(ResourceKey<? extends Registry<?>> registry, ResourceLocation tag, int kind, Object[] values) {
        public static final int ADD = 0, REMOVE = 1, CLEAR = 2;
    }

    final List<Op> ops = new ArrayList<>();

    /** 引擎用。 */
    public TagEdits() {}

    public <T> void add(ResourceKey<? extends Registry<T>> registry, String tag, Object... values) {
        ops.add(new Op(registry, ResourceLocation.parse(tag), Op.ADD, values));
    }

    public <T> void remove(ResourceKey<? extends Registry<T>> registry, String tag, Object... values) {
        ops.add(new Op(registry, ResourceLocation.parse(tag), Op.REMOVE, values));
    }

    public <T> void clear(ResourceKey<? extends Registry<T>> registry, String tag) {
        ops.add(new Op(registry, ResourceLocation.parse(tag), Op.CLEAR, new Object[0]));
    }

    /** 物品标签加条目的简写。 */
    public void items(String tag, ItemLike... items) {
        add(Registries.ITEM, tag, (Object[]) items);
    }

    public List<Op> ops() {
        return ops;
    }

    public boolean isEmpty() {
        return ops.isEmpty();
    }

    /** 引擎用：把改动作用到 {@code tags}（这个注册表原来的标签，会被改）。展开 {@code #标签} 用 {@code expand}（改动前的内容）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> void apply(Registry<T> registry, List<Op> ops, Map<TagKey<T>, List<Holder<T>>> tags) {
        Map<TagKey<T>, List<Holder<T>>> before = Map.copyOf(tags);
        for (Op op : ops) {
            if (!op.registry().equals(registry.key())) {
                continue;
            }
            TagKey<T> key = TagKey.create((ResourceKey) registry.key(), op.tag());
            Set<Holder<T>> set = new LinkedHashSet<>(tags.getOrDefault(key, List.of()));
            switch (op.kind()) {
                case Op.CLEAR -> set.clear();
                case Op.ADD -> { for (Object v : op.values()) set.addAll(resolve(registry, v, before)); }
                case Op.REMOVE -> { for (Object v : op.values()) set.removeAll(resolve(registry, v, before)); }
                default -> {}
            }
            tags.put(key, new ArrayList<>(set));
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> List<Holder<T>> resolve(Registry<T> registry, Object v, Map<TagKey<T>, List<Holder<T>>> before) {
        if (v instanceof String s && s.startsWith("#")) {
            return before.getOrDefault(TagKey.create((ResourceKey) registry.key(), ResourceLocation.parse(s.substring(1))), List.of());
        }
        if (v instanceof TagKey<?> t) {
            return before.getOrDefault((TagKey<T>) t, List.of());
        }
        ResourceLocation id;
        if (v instanceof String s) {
            id = ResourceLocation.parse(s);
        } else if (v instanceof ResourceLocation rl) {
            id = rl;
        } else {
            Object obj = v instanceof ItemLike il && registry.key().equals(Registries.ITEM) ? il.asItem() : v;
            id = registry.getKey((T) obj);
        }
        if (id == null) {
            throw new IllegalArgumentException("Not in " + registry.key().location() + ": " + v);
        }
        return registry.getHolder(id).map(h -> List.<Holder<T>>of(h))
                .orElseThrow(() -> new IllegalArgumentException("Not in " + registry.key().location() + ": " + v));
    }

    /** 引擎用：哪些注册表有改动。 */
    public Set<ResourceKey<? extends Registry<?>>> registries() {
        Set<ResourceKey<? extends Registry<?>>> out = new LinkedHashSet<>();
        for (Op op : ops) {
            out.add(op.registry());
        }
        return out;
    }

    /** 引擎用：在这个注册表访问里找注册表。 */
    public static Registry<?> registry(RegistryAccess access, ResourceKey<? extends Registry<?>> key) {
        return access.registryOrThrow((ResourceKey) key);
    }
}
