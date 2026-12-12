package com.gaodynasty.gdynworld.internal.building;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 色彩可变的块(大呼，地毯，混凝土，三角洲，彩色玻璃，蜡烛......),在蓝图中，它们的颜色不重要：任何已建的颜色计数，任何同类颜色都可以用作材料。建筑者将它们放在其派系的颜色中。
 */
public final class Dyeables {
    private static final Set<String> FAMILIES = Set.of("wool", "carpet", "concrete", "concrete_powder", "terracotta",
            "glazed_terracotta", "stained_glass", "stained_glass_pane", "candle");
    /** 最长的颜色名字首先，所以"光蓝羊毛"不读为"蓝色". */
    private static final List<DyeColor> COLORS = Arrays.stream(DyeColor.values())
            .sorted(Comparator.comparingInt((DyeColor c) -> c.getName().length()).reversed()).toList();
    private static final Map<Block, String> CACHE = new java.util.concurrent.ConcurrentHashMap<>();   // 后台完整度复核也读

    private Dyeables() {}

    /** 彩色方块的种类("Wool..."),或null,如果其颜色是它的一部分。 */
    @Nullable
    public static String family(Block block) {
        return CACHE.computeIfAbsent(block, b -> {
            ResourceLocation id = BuiltInRegistries.BLOCK.getKey(b);
            if (!"minecraft".equals(id.getNamespace())) {
                return "";
            }
            for (DyeColor c : COLORS) {
                String prefix = c.getName() + "_";
                if (id.getPath().startsWith(prefix) && FAMILIES.contains(id.getPath().substring(prefix.length()))) {
                    return id.getPath().substring(prefix.length());
                }
            }
            return "";
        }).isEmpty() ? null : CACHE.get(block);
    }

    @Nullable
    public static String family(Item item) {
        return item instanceof BlockItem b ? family(b.getBlock()) : null;
    }

    /** {@code current}是 蓝图对该格位所要求的 (任何颜色)? */
    public static boolean matches(BlockState current, BlockState target) {
        if (current.is(target.getBlock())) {
            return true;
        }
        String f = family(target.getBlock());
        return f != null && f.equals(family(current.getBlock()));
    }

    /** 此堆栈是否可用于构建此状态( 任何颜色的彩色) ? */
    public static boolean fits(ItemStack stack, BlockState target) {
        if (stack.is(target.getBlock().asItem())) {
            return true;
        }
        String f = family(target.getBlock());
        return f != null && f.equals(family(stack.getItem()));
    }

    /** 同样的块在另一个颜色 (其它属性保持);如果没有颜色，则不变。 */
    public static BlockState recolor(BlockState state, @Nullable DyeColor color) {
        String f = family(state.getBlock());
        if (f == null || color == null) {
            return state;
        }
        Block other = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(color.getName() + "_" + f));
        if (other == Blocks.AIR) {
            return state;
        }
        BlockState out = other.defaultBlockState();
        for (Property<?> p : state.getProperties()) {
            out = copy(state, out, p);
        }
        return out;
    }

    private static <T extends Comparable<T>> BlockState copy(BlockState from, BlockState to, Property<T> p) {
        return to.hasProperty(p) ? to.setValue(p, from.getValue(p)) : to;
    }
}
