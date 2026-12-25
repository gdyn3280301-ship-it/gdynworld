package com.gaodynasty.gdynworld.internal.state;

import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * 一种方块（或流体）的全部状态，按原版生成的顺序排成一个数组。属性是各位数字，状态的下标就是这个数，
 * 改一个属性等于把那一位换掉，直接算出新下标。原版是每个状态各存一张「改成什么是谁」的表，状态多的方块光表就几十上百 KB。
 */
public final class StateGrid {
    /** 每个状态上记着自己的那份和下标，mixin 加的。 */
    public interface Cell {
        void gdynworld$place(StateGrid grid, int index);
    }

    private record Last(Map<?, ?> source, @Nullable StateGrid grid) {}

    /** 原版对同一种方块的每个状态各调一次，传的是同一张表。 */
    private static volatile @Nullable Last last;

    private final Object[] states;
    private final Property<?>[] properties;
    private final Object[][] values;
    private final int[] step;

    private StateGrid(Object[] states, Property<?>[] properties) {
        this.states = states;
        this.properties = properties;
        values = new Object[properties.length][];
        step = new int[properties.length];
        int size = 1;
        for (int i = properties.length - 1; i >= 0; i--) {
            values[i] = properties[i].getPossibleValues().toArray();
            step[i] = size;
            size *= values[i].length;
        }
    }

    /** 给这个状态找到它那份。顺序和想的不一样（别的模组改过）就是 false，照原版来。 */
    public static boolean place(StateHolder<?, ?> state, Map<? extends Map<Property<?>, Comparable<?>>, ?> all) {
        Last l = last;
        if (l == null || l.source != all) {
            l = new Last(all, build(all));
            if (l.grid != null) for (int i = 0; i < l.grid.states.length; i++) ((Cell) l.grid.states[i]).gdynworld$place(l.grid, i);
            last = l;
        }
        return l.grid != null;
    }

    /** 全部登记完以后调，别一直拿着最后那种方块的表。 */
    public static void done() {
        last = null;
    }

    private static @Nullable StateGrid build(Map<? extends Map<Property<?>, Comparable<?>>, ?> all) {
        if (all.isEmpty()) return null;
        Property<?>[] properties = all.keySet().iterator().next().keySet().toArray(Property<?>[]::new);
        StateGrid g = new StateGrid(all.values().toArray(), properties);
        int i = 0;
        for (var e : all.entrySet()) {
            if (e.getKey().size() != properties.length || !(e.getValue() instanceof Cell)) return null;
            int at = 0;
            for (int k = 0; k < properties.length; k++) {
                int v = g.index(k, e.getKey().get(properties[k]));
                if (v < 0) return null;
                at += v * g.step[k];
            }
            if (at != i++) return null;
        }
        return i == (properties.length == 0 ? 1 : g.step[0] * g.values[0].length) ? g : null;
    }

    private int index(int property, @Nullable Object value) {
        Object[] all = values[property];
        for (int i = 0; i < all.length; i++) if (all[i] == value || all[i].equals(value)) return i;
        return -1;
    }

    /** 下标 {@code from} 的状态把这个属性从 {@code old} 改成 {@code now}；没有这个值是 null。 */
    public @Nullable Object with(int from, Object property, Object old, Object now) {
        for (int k = 0; k < properties.length; k++) {
            if (properties[k] != property) continue;
            int to = index(k, now);
            return to < 0 ? null : states[from + (to - index(k, old)) * step[k]];
        }
        return null;
    }
}
