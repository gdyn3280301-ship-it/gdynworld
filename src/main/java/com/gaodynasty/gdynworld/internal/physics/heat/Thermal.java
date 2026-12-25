package com.gaodynasty.gdynworld.internal.physics.heat;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 各种方块怎么传热、怎么胀、能不能烧。全从原版属性推，模组方块不用配。 */
public final class Thermal {
    private record Rule(double conduct, double expand) {}

    private static final Map<Block, List<Rule>> RULES = new IdentityHashMap<>();

    private Thermal() {}

    public static Handle set(ScriptBase owner, Block block, double conduct, double expand) {
        if (!(conduct <= 0.15) || !(expand <= 50)) throw new IllegalArgumentException("Invalid thermal material");
        var r = new Rule(conduct, expand);
        RULES.computeIfAbsent(block, b -> new ArrayList<>()).add(r);
        return owner.own(new Handle() {
            private boolean on = true;

            @Override public void close() {
                if (!on) return;
                on = false;
                var list = RULES.get(block);
                list.removeIf(x -> x == r);
                if (list.isEmpty()) RULES.remove(block);
                owner.disown(this);
            }

            @Override public boolean active() {
                return on;
            }
        });
    }

    private static Rule rule(BlockState s) {
        var list = RULES.isEmpty() ? null : RULES.get(s.getBlock());
        return list == null ? null : list.get(list.size() - 1);
    }

    private static boolean copper(BlockState s) {
        var t = s.getSoundType();
        return t == SoundType.COPPER || t == SoundType.COPPER_GRATE || t == SoundType.COPPER_BULB || BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().contains("copper");
    }

    /** 每步（四分之一秒）按温差传过去几成。 */
    static double conduct(BlockState s) {
        var r = rule(s);
        if (r != null && r.conduct >= 0) return r.conduct;
        if (copper(s)) return 0.12;
        if (Materials.give(s) > 0) return 0.05;
        if (s.is(BlockTags.WOOL) || s.is(BlockTags.LEAVES)) return 0.001;
        return flammable(s) ? 0.003 : s.is(Blocks.BRICKS) || s.is(BlockTags.TERRACOTTA) ? 0.003 : 0.012;
    }

    static double expand(BlockState s) {
        var r = rule(s);
        if (r != null && r.expand >= 0) return r.expand;
        return copper(s) ? 3 : Materials.give(s) > 0 ? 2 : 1;
    }

    /** 每升一度要多少能量。 */
    static double capacity(BlockState s) {
        return 25 * Math.max(0.15, Materials.weight(s));
    }

    static boolean flammable(BlockState s) {
        return !s.isAir() && s.isFlammable(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, Direction.UP);
    }

    /** 这种方块自己是火源，多热；不是就返回 0。 */
    static double source(BlockState s) {
        if (s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return 1100;
        if (s.is(BlockTags.FIRE)) return s.is(Blocks.SOUL_FIRE) ? 1000 : 750;
        if (s.is(Blocks.MAGMA_BLOCK)) return 500;
        return s.is(BlockTags.CAMPFIRES) && s.getValue(CampfireBlock.LIT) ? 600 : 0;
    }

    /** 这么热、烧成这样还剩几成强度。 */
    static float strength(BlockState s, double t, double charred) {
        double f = Materials.give(s) > 0 ? 1 - Math.clamp((t - 450) / 700, 0, 0.85) : 1;
        return (float) (f * (1 - 0.9 * charred));
    }
}
