package com.gaodynasty.gdynworld.internal.physics.backend;

import com.gaodynasty.gdynworld.api.physics.Handle;
import com.gaodynasty.gdynworld.api.script.ScriptBase;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.neoforged.neoforge.common.Tags;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** 一格方块多重、多容易弯、弯了回不回得来。默认全从原版属性推出来，模组方块不用配；脚本可以改。 */
public final class Materials {
    private record Rule(double value, double drag, com.gaodynasty.gdynworld.api.physics.Penetration medium) {
        Rule(double value, double drag) { this(value,drag,null); }
    }

    public static Handle penetration(ScriptBase owner, Block block, com.gaodynasty.gdynworld.api.physics.Penetration profile) {
        return set(owner,SUPPORT,block,new Rule(profile.yieldStrength(),profile.viscosity(),profile));
    }

    private static final Map<Block, List<Rule>> WEIGHTS = new IdentityHashMap<>(), BENDS = new IdentityHashMap<>(), GIVES = new IdentityHashMap<>();

    private static final Map<Block, List<Rule>> SUPPORT = new IdentityHashMap<>();

    private Materials() {}

    /** Generic impact scans must not pay fracture damage a second time for this cell. */
    public static boolean penetrable(BlockState state,boolean moving) {
        var r = rule(SUPPORT,state);
        return r != null && r.medium != null && !state.hasBlockEntity()
                && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.yieldingTerrain()
                && (!moving || com.gaodynasty.gdynworld.internal.config.GdynServerConfig.pairYield())
                && com.gaodynasty.gdynworld.api.physics.PhysicsRule.IMPACT.on()
                && com.gaodynasty.gdynworld.api.physics.PhysicsRule.TERRAIN.on();
    }

    public static Handle bearing(ScriptBase owner, Block block, double force, double drag) {
        if (!(force >= 0.01 && force <= 1e9 && drag >= 0 && drag <= 1e6))
            throw new IllegalArgumentException("Invalid terrain bearing");
        return set(owner, SUPPORT, block, new Rule(force, drag));
    }

    public static com.gaodynasty.gdynworld.internal.physics.solver.Grid.Bearing bearing(BlockState s) {
        var custom = rule(SUPPORT, s);
        double force, drag;
        float unsupported = .15F;
        boolean brittle = false;
        if (custom != null) {
            force = custom.value;
            drag = custom.drag;
        } else {
            var sound = s.getSoundType();
            if (s.is(net.minecraft.tags.BlockTags.LEAVES)) { force = .15; drag = .01; }
            else if (snow(s)) { force = 12; drag = 4.5; }
            else if (granular(s)) { force = 35; drag = 8.0; }
            else if (s.is(net.minecraft.tags.BlockTags.FENCES) || s.is(net.minecraft.tags.BlockTags.FENCE_GATES)
                    || s.is(net.minecraft.tags.BlockTags.WOODEN_DOORS) || s.is(net.minecraft.tags.BlockTags.WOODEN_TRAPDOORS)
                    || s.is(Tags.Blocks.GLASS_PANES) || s.is(Blocks.BAMBOO)) {
                force = 35; drag = 4.0; brittle = true;
            }
            else if (s.is(Blocks.FARMLAND) || s.is(Blocks.DIRT_PATH)) { force = 110; drag = 10.0; }
            else if (sound == SoundType.GLASS || s.is(net.minecraft.tags.BlockTags.ICE)) {
                force = 120; drag = .2; unsupported = .01F; brittle = true;
            }
            else if (s.is(net.minecraft.tags.BlockTags.WOOL) || s.is(Blocks.HAY_BLOCK) || s.is(Blocks.MOSS_BLOCK)) {
                force = 40; drag = 6.0;
            }
            else if (s.is(net.minecraft.tags.BlockTags.LOGS)) { force = 380; drag = 18.0; }
            else if (s.is(net.minecraft.tags.BlockTags.DIRT)) { force = 480; drag = 36.0; }
            else if (s.is(net.minecraft.tags.BlockTags.PLANKS)) { force = 3000; drag = 35; }
            else return null;
        }
        return new com.gaodynasty.gdynworld.internal.physics.solver.Grid.Bearing((float) force, (float) drag, s, unsupported, brittle,
                custom == null ? null : custom.medium);
    }

    public static boolean snow(BlockState state) {
        return state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.SNOW) || state.is(Blocks.POWDER_SNOW);
    }

    public static boolean granular(BlockState state) {
        return state.is(Blocks.SAND) || state.is(Blocks.RED_SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.SOUL_SAND);
    }

    public static Handle weight(ScriptBase owner, Block block, double weight) {
        if (!(weight >= 0.01 && weight <= 1000)) throw new IllegalArgumentException("Invalid block weight");
        return set(owner, WEIGHTS, block, weight);
    }

    public static Handle bend(ScriptBase owner, Block block, double times) {
        if (!(times >= 0 && times <= 50)) throw new IllegalArgumentException("Invalid bendiness");
        return set(owner, BENDS, block, times);
    }

    public static Handle give(ScriptBase owner, Block block, double times) {
        if (!(times >= 0 && times <= 10)) throw new IllegalArgumentException("Invalid ductility");
        return set(owner, GIVES, block, times);
    }

    private static Handle set(ScriptBase owner, Map<Block, List<Rule>> rules, Block block, double value) {
        return set(owner, rules, block, new Rule(value, 0));
    }

    private static Handle set(ScriptBase owner, Map<Block, List<Rule>> rules, Block block, Rule rule) {
        rules.computeIfAbsent(block, b -> new ArrayList<>()).add(rule);
        Surfaces.touch();
        return owner.own(new Handle() {
            private boolean on = true;

            @Override public void close() {
                if (!on) return;
                on = false;
                var list = rules.get(block);
                list.removeIf(r -> r == rule);
                if (list.isEmpty()) rules.remove(block);
                Surfaces.touch();
                owner.disown(this);
            }

            @Override public boolean active() {
                return on;
            }
        });
    }

    private static Rule rule(Map<Block, List<Rule>> rules, BlockState s) {
        var list = rules.isEmpty() ? null : rules.get(s.getBlock());
        return list == null ? null : list.get(list.size() - 1);
    }

    private static double hardness(BlockState s) {
        float h = s.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        return h < 0 ? 50 : h;   // 挖不动的
    }

    /** 一整格多重，石头是 1。越硬越重，开了平方，不然黑曜石有三十块石头那么重。 */
    public static double weight(BlockState s) {
        var r = rule(WEIGHTS, s);
        return r != null ? r.value : natural(s);
    }

    /** 没被脚本改过的重量。 */
    public static double natural(BlockState s) {
        if (s.is(net.minecraft.tags.BlockTags.WOOL)) return 0.1;   // 就是一层布，不然气球飞不起来
        return tough(s);
    }

    /** 按硬度算的重量，算结实不结实用：布再轻也不会一扯就断。 */
    public static double tough(BlockState s) {
        return Math.max(0.1, Math.sqrt(hardness(s) / 1.5));
    }

    /** 撞上去多疼，石头是 1。越软形变越久，越不疼。 */
    public static double hard(BlockState s) {
        return Math.min(1, Math.pow(Math.max(1, bend(s)), -1.5) * (s.is(net.minecraft.tags.BlockTags.WOOL) || s.is(net.minecraft.world.level.block.Blocks.HAY_BLOCK) ? 0.5 : 1));
    }

    /** 弯过头以后留下来多少，铁是 1，0 是全弹回来。原版听着像金属的都算，越软的留得越多；宝石块听着也像，但是脆的。 */
    public static double give(BlockState s) {
        var r = rule(GIVES, s);
        if (r != null) return r.value;
        var sound = s.getSoundType();
        boolean metal = sound == SoundType.METAL || sound == SoundType.COPPER || sound == SoundType.NETHERITE_BLOCK || sound == SoundType.CHAIN || sound == SoundType.LANTERN || sound == SoundType.ANVIL || sound == SoundType.COPPER_GRATE;
        if (!metal || s.is(Tags.Blocks.STORAGE_BLOCKS_DIAMOND) || s.is(Tags.Blocks.STORAGE_BLOCKS_EMERALD) || s.is(Tags.Blocks.STORAGE_BLOCKS_LAPIS) || s.is(Tags.Blocks.STORAGE_BLOCKS_REDSTONE)) return 0;
        return Math.clamp(5 / Math.max(0.1, hardness(s)), 0.1, 2);
    }

    /** 同样吃力时比石头多弯几倍。软的多弯一点；会粘住邻居的（黏液块、蜂蜜块和模组里同类的）很容易弯。 */
    public static double bend(BlockState s) {
        var r = rule(BENDS, s);
        if (r != null) return r.value;
        return s.isStickyBlock() ? 20 : Math.clamp(Math.sqrt(1.5 / Math.max(0.1, hardness(s))), 0.5, 2);
    }
}
