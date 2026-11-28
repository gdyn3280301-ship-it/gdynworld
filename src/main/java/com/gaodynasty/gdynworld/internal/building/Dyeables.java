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
 * Colour-variable blocks (wool, carpet, concrete, terracotta, stained glass, candles...). In a
 * blueprint their colour doesn't matter: any colour counts as built and any colour of the same
 * kind can be used as material; builders place them in their faction's colour.
 */
public final class Dyeables {
    private static final Set<String> FAMILIES = Set.of("wool", "carpet", "concrete", "concrete_powder", "terracotta",
            "glazed_terracotta", "stained_glass", "stained_glass_pane", "candle");
    /** Longest colour names first, so "light_blue_wool" isn't read as "blue". */
    private static final List<DyeColor> COLORS = Arrays.stream(DyeColor.values())
            .sorted(Comparator.comparingInt((DyeColor c) -> c.getName().length()).reversed()).toList();
    private static final Map<Block, String> CACHE = new HashMap<>();

    private Dyeables() {}

    /** The kind of a coloured block ("wool"...), or null if its colour is part of what it is. */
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

    /** Is {@code current} what the blueprint wants at that cell (any colour of a coloured kind)? */
    public static boolean matches(BlockState current, BlockState target) {
        if (current.is(target.getBlock())) {
            return true;
        }
        String f = family(target.getBlock());
        return f != null && f.equals(family(current.getBlock()));
    }

    /** Can this stack be used to build that state (any colour of a coloured kind)? */
    public static boolean fits(ItemStack stack, BlockState target) {
        if (stack.is(target.getBlock().asItem())) {
            return true;
        }
        String f = family(target.getBlock());
        return f != null && f.equals(family(stack.getItem()));
    }

    /** The same block in another colour (other properties kept); unchanged if it isn't coloured. */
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
