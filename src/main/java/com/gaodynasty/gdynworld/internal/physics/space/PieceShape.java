package com.gaodynasty.gdynworld.internal.physics.space;

import com.gaodynasty.gdynworld.internal.physics.backend.Materials;
import com.gaodynasty.gdynworld.internal.physics.backend.Surfaces;
import com.gaodynasty.gdynworld.internal.physics.solver.Grid;
import com.gaodynasty.gdynworld.internal.physics.solver.Skin;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.function.Consumer;

/** 一片方块的碰撞形状和重量，服务端和客户端各算各的。整格的进位图合并成大盒子，半砖、楼梯、箱子按原样一格一格记。 */
public final class PieceShape {
    /** 不是整格的一格：盒子（格子坐标）和总重。 */
    public record Loose(List<AABB> boxes, double mass, @org.jetbrains.annotations.Nullable Skin skin,
                        @org.jetbrains.annotations.Nullable com.gaodynasty.gdynworld.internal.slot.content.BlockHull hull,
                        @org.jetbrains.annotations.Nullable net.minecraft.world.phys.Vec3 center) {}

    /** 整格方块，求解器直接用它。 */
    public final Grid grid = new Grid(true);
    public final Long2ObjectLinkedOpenHashMap<Loose> loose = new Long2ObjectLinkedOpenHashMap<>();

    /** 撑得起东西的格子，各能承受多大的拉应力。挖断没有、会不会压断都看它；火把、红石不在里面。 */
    public final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap strong = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap();
    /** 比石头多弯几倍，没有的格子是 1。 */
    private final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap give = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap(0);
    private final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap bend = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap();

    {
        bend.defaultReturnValue(1);
        give.defaultReturnValue(0);
    }

    /** 木头做的，浮得起来。 */
    public final it.unimi.dsi.fastutil.longs.LongOpenHashSet light = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    /** 石头、砖、玻璃这样抗压不抗拉的。 */
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet rock = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    /** 形状变一次加一。 */
    public java.util.Set<net.minecraft.world.level.block.Block> decorative = java.util.Set.of();
    public int version;

    public double mass(BlockPos c) {
        Loose l = loose.get(c.asLong());
        return l != null ? l.mass : grid.mass(c.getX(), c.getY(), c.getZ());
    }

    /** 重看这些格子，返回形状或重量变了没有。{@code base} 是第 (0,0,0) 格在 level 里的位置。 */
    public boolean refresh(BlockGetter level, BlockPos base, LongIterable cells) {
        boolean any = false;
        var at = new BlockPos.MutableBlockPos();
        for (long c : cells) {
            int x = BlockPos.getX(c), y = BlockPos.getY(c), z = BlockPos.getZ(c);
            at.setWithOffset(base, x, y, z);
            BlockState s = level.getBlockState(at);
            if (!decorative.isEmpty() && decorative.contains(s.getBlock()))
                s = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            Loose old = loose.remove(c), next = null;
            double full = 0;
            Skin skin = s.isAir() ? null : Surfaces.skin(s);
            if (!s.isAir() && !HullBlock.is(s)) {
                var shape = s.getCollisionShape(level, at);
                var hull = s.getBlock() instanceof com.gaodynasty.gdynworld.internal.slot.content.SlotBlock block
                        ? block.hull(s) : null;
                if (hull != null) {
                    var boxes = shape.toAabbs().stream().map(b -> b.move(x,y,z)).toList();
                    next = new Loose(boxes, Math.max(0.01,hull.form.volume*Materials.weight(s)),skin,hull,hull.center.add(x,y,z));
                } else if (s.isCollisionShapeFullBlock(level, at)) full = Materials.weight(s);
                else if (!shape.isEmpty()) {
                    List<AABB> boxes = shape.toAabbs().stream().filter(b -> b.getXsize() > 0.01 && b.getYsize() > 0.01 && b.getZsize() > 0.01).map(b -> b.move(x, y, z)).toList();
                    double volume = 0;
                    for (AABB b : boxes) volume += b.getXsize() * b.getYsize() * b.getZsize();
                    if (!boxes.isEmpty()) next = new Loose(boxes, Math.max(0.01, volume * Materials.weight(s)), skin, null, null);
                }
            }
            if (next != null || full > 0) strong.put(c, (float) (strength(s) * (full > 0 ? 1 : Math.clamp(next.mass / Materials.weight(s), 0.1, 1))));
            else if (s.is(net.minecraft.world.level.block.Blocks.MOVING_PISTON)) strong.put(c, (float) strength(net.minecraft.world.level.block.Blocks.PISTON.defaultBlockState()));   // 推到一半的
            else strong.remove(c);
            if (strong.containsKey(c) && s.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_AXE)) light.add(c);
            else light.remove(c);
            if (strong.containsKey(c) && Materials.give(s) == 0 && Materials.bend(s) <= 1 && !s.is(net.minecraft.tags.BlockTags.MINEABLE_WITH_AXE)) rock.add(c);
            else rock.remove(c);
            float was = bend.get(c), now = strong.containsKey(c) ? (float) Materials.bend(s) : 1;
            if (now == 1) bend.remove(c);
            else bend.put(c, now);
            any |= was != now;
            was = give.get(c);
            now = strong.containsKey(c) ? (float) Materials.give(s) : 0;
            if (now == 0) give.remove(c);
            else give.put(c, now);
            any |= was != now;
            if (next != null) loose.put(c, next);
            any |= next == null ? old != null : !next.equals(old);
            if (grid.solid(x, y, z) != full > 0 || full > 0) {
                any |= grid.solid(x, y, z) != full > 0 || full != grid.mass(x, y, z);
                grid.set(x, y, z, full);
                if (full > 0 && level instanceof SpaceLevel)
                    grid.bearing(x, y, z, !s.hasBlockEntity() && com.gaodynasty.gdynworld.internal.config.GdynServerConfig.pairYield()
                            ? Materials.bearing(s) : null);
                grid.surface(x, y, z, skin == null ? -1 : skin.friction(0), skin == null ? 0 : skin.bounce());
            }
        }
        if (any) version++;
        return any;
    }

    /**
     * 能承受的拉应力。按「这种方块伸出去一条，多长会被自己的重量压断」定（脚本改重了的会断得更早），越抗爆的越长：羊毛、泥土十几格，木板二十来格，石头和铁二十七格，黑曜石七十格。
     * 挂了重物、甩得快、撞上东西会断得更早。
     */
    public static double strength(BlockState s) {
        double span = 10 + 6 * Math.log1p(Math.max(0, s.getBlock().getExplosionResistance())) / Math.log(2);
        return 3 * span * span * Materials.tough(s) * 19.62;
    }

    /** 撑得起东西的格子，x y z 接着排。次序固定，同样的船两端算出同样的骨架。 */
    public int[] strongCells() {
        long[] cells = strong.keySet().toLongArray();
        java.util.Arrays.sort(cells);
        int[] at = new int[cells.length * 3];
        for (int i = 0; i < cells.length; i++) {
            at[i * 3] = BlockPos.getX(cells[i]);
            at[i * 3 + 1] = BlockPos.getY(cells[i]);
            at[i * 3 + 2] = BlockPos.getZ(cells[i]);
        }
        return at;
    }

    /** 骨架。{@code held} 问这一格贴没贴在模型上。 */
    public com.gaodynasty.gdynworld.internal.physics.solver.Stress frame(int[] at, java.util.function.Predicate<BlockPos> held) {
        int n = at.length / 3;
        float[] mass = new float[n], hard = new float[n], soft = new float[n], set = new float[n];
        boolean[] fixed = new boolean[n], stone = new boolean[n];
        for (int i = 0; i < n; i++) {
            BlockPos c = new BlockPos(at[i * 3], at[i * 3 + 1], at[i * 3 + 2]);
            mass[i] = (float) mass(c);
            hard[i] = strong.get(c.asLong());
            soft[i] = bend.get(c.asLong());
            set[i] = give.get(c.asLong());
            fixed[i] = held.test(c);
            stone[i] = rock.contains(c.asLong());
        }
        var out = new com.gaodynasty.gdynworld.internal.physics.solver.Stress(at, mass, hard, fixed, soft, set);
        out.stone = stone;
        return out;
    }

    /** 有没有撑得起物体的格子。 */
    public boolean empty() {
        return grid.cells() == 0 && loose.isEmpty();
    }

    /** 所有碰撞盒，格子坐标。求解器闲着的时候才能调。 */
    public void boxes(Consumer<AABB> out) {
        grid.boxes((a, b, c, d, e, f) -> out.accept(new AABB(a, b, c, d, e, f)));
        for (Loose l : loose.values()) l.boxes.forEach(out);
    }
}
