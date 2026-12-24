package com.gaodynasty.gdynworld.internal.client.far;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

/** 一个区块的拷贝（主线程拍），压成 16×16 列分段（远景线程算）。 */
final class FarCapture extends com.gaodynasty.gdynworld.internal.far.FarScan {
    final int chunkX, chunkZ;
    private final int minY, height;
    private final boolean hasSky;
    private final PalettedContainer<BlockState>[] states;
    private final PalettedContainerRO<Holder<Biome>>[] biomes;
    private final DataLayer[] sky, block;

    @SuppressWarnings("unchecked")
    FarCapture(ClientLevel level, LevelChunk chunk) {
        chunkX = chunk.getPos().x;
        chunkZ = chunk.getPos().z;
        minY = level.getMinBuildHeight();
        height = level.getHeight();
        hasSky = level.dimensionType().hasSkyLight();
        var sections = chunk.getSections();
        states = new PalettedContainer[sections.length];
        biomes = new PalettedContainerRO[sections.length];
        sky = new DataLayer[sections.length];
        block = new DataLayer[sections.length];
        var light = level.getLightEngine();
        for (int i = 0; i < sections.length; i++) {
            if (!sections[i].hasOnlyAir()) states[i] = sections[i].getStates().copy();
            biomes[i] = sections[i].getBiomes();
            var pos = SectionPos.of(chunk.getPos(), chunk.getSectionYFromSectionIndex(i));
            sky[i] = light.getLayerListener(LightLayer.SKY).getDataLayerData(pos);
            block[i] = light.getLayerListener(LightLayer.BLOCK).getDataLayerData(pos);
        }
    }

    @Override
    protected BlockState state(int x, int y, int z) {
        int i = y - minY >> 4;
        if (i < 0 || i >= states.length || states[i] == null) return Blocks.AIR.defaultBlockState();
        return states[i].get(x, y - minY & 15, z);
    }

    @Override
    protected boolean empty(int y) {
        int i = y - minY >> 4;
        return i < 0 || i >= states.length || states[i] == null;
    }

    @Override
    protected int sky(int x, int y, int z) {
        int i = y - minY >> 4, in = y - minY & 15;
        if (i < 0) return 0;
        for (; i < sky.length; i++, in = 0) if (sky[i] != null) return sky[i].get(x, in, z);   // 没有的一段照原版读上面那段的最底层
        return 15;
    }

    @Override
    protected int light(int x, int y, int z) {
        int i = y - minY >> 4;
        return i < 0 || i >= block.length || block[i] == null ? 0 : block[i].get(x, y - minY & 15, z);
    }

    /** 每列一格；有没见过的方块返回 null，过会儿再来。 */
    int @Nullable [][] columns(FarBlocks blocks) {
        int high = states.length - 1;
        while (high >= 0 && states[high] == null) high--;
        int floor = minY;
        if (hasSky) {   // 照不到天的那些段不用看
            int i = 0;
            while (i <= high && sky[i] != null && dark(sky[i])) i++;
            floor = minY + i * 16;
        }
        var paint = new FarPaint(blocks, minY, height);
        int[][] out = new int[256][];
        boolean unknown = false;
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int cx = x, cz = z;
            int[] c = high < 0 ? FarTile.EMPTY : paint.column(column(x, z, minY + high * 16 + 15, floor, hasSky), (chunkX << 4) + x, (chunkZ << 4) + z, y -> biome(cx, y, cz));
            if (c == null) unknown = true;
            else out[z << 4 | x] = c;
        }
        return unknown ? null : out;
    }

    private static boolean dark(DataLayer l) {
        if (l.isEmpty()) return true;
        for (byte b : l.getData()) if (b != 0) return false;
        return true;
    }

    private Biome biome(int x, int y, int z) {
        return biomes[Math.clamp(y - minY >> 4, 0, biomes.length - 1)].get(x >> 2, y - minY >> 2 & 3, z >> 2).value();
    }
}
