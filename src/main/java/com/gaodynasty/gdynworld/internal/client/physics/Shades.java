package com.gaodynasty.gdynworld.internal.client.physics;

import com.gaodynasty.gdynworld.internal.physics.space.HullBlock;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;

/** 拿起来了、还没离开原地的方块：地图上那格已经空了，但是脚边、墙角的暗圈要留着，不然地面会忽然亮一块。 */
public final class Shades {
    /** 编译区段的线程也读，所以只整个换掉，不改里面。 */
    private static volatile LongOpenHashSet shown;
    private static final LongOpenHashSet all = new LongOpenHashSet(), sections = new LongOpenHashSet();

    private Shades() {}

    static void set(BlockPos at, boolean on) {
        if (!(on ? all.add(at.asLong()) : all.remove(at.asLong()))) return;
        for (int i = 0; i < 8; i++) sections.add(SectionPos.asLong(at.getX() + ((i & 1) == 0 ? -1 : 1) >> 4, at.getY() + ((i & 2) == 0 ? -1 : 1) >> 4, at.getZ() + ((i & 4) == 0 ? -1 : 1) >> 4));
    }

    static void clear() {
        all.clear();
        sections.clear();
        shown = null;
    }

    /** 这一批改完了，区段才重画。 */
    static void flush() {
        if (sections.isEmpty()) return;
        shown = all.isEmpty() ? null : all.clone();
        for (long s : sections.toLongArray()) Minecraft.getInstance().levelRenderer.setSectionDirty(SectionPos.x(s), SectionPos.y(s), SectionPos.z(s));
        sections.clear();
    }

    public static BlockState of(BlockState real, BlockPos pos) {
        var now = shown;
        return now != null && real.isAir() && now.contains(pos.asLong()) ? HullBlock.shade() : real;
    }
}
