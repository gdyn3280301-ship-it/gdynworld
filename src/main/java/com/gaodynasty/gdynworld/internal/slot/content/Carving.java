package com.gaodynasty.gdynworld.internal.slot.content;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.*;
import java.util.*;

/** Immutable palette and bit-packed indices. Air is always index zero. */
public final class Carving {
    public static final int SIZE = 4096;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private final BlockState[] palette;
    private final long[] words;
    private final int bits, perWord, mask;
    private final VoxelShape shape;
    public final int count;

    public Carving(BlockState[] cells) {
        if (cells.length != SIZE) throw new IllegalArgumentException("Expected 4096 cells");
        var ids = new LinkedHashMap<BlockState,Integer>();
        ids.put(AIR,0);
        for (BlockState s : cells) if (s!=null && !s.isAir()) ids.computeIfAbsent(s,k->ids.size());
        if (ids.size()>257) throw new IllegalArgumentException("At most 256 materials per carved block");
        palette=ids.keySet().toArray(BlockState[]::new);
        bits=Math.max(1,32-Integer.numberOfLeadingZeros(palette.length-1));
        perWord=64/bits;
        mask=(1<<bits)-1;
        words=new long[(SIZE+perWord-1)/perWord];
        var grid=new BitSetDiscreteVoxelShape(16,16,16);
        int filled=0;
        for(int i=0;i<SIZE;i++) {
            var state=cells[i];
            if(state==null || state.isAir()) continue;
            words[i/perWord]|=(long)ids.get(state)<<((i%perWord)*bits);
            grid.fill(i&15,i>>8,(i>>4)&15);
            filled++;
        }
        count=filled;
        shape=filled==0 ? Shapes.empty() : filled==SIZE ? Shapes.block() : new GridShape(grid);
    }

    private static final class GridShape extends ArrayVoxelShape {
        private static final double[] COORDS=java.util.stream.IntStream.rangeClosed(0,16).mapToDouble(i->i/16.0).toArray();
        private volatile List<net.minecraft.world.phys.AABB> boxes;
        GridShape(BitSetDiscreteVoxelShape grid) { super(grid,COORDS,COORDS,COORDS); }
        @Override public List<net.minecraft.world.phys.AABB> toAabbs() {
            var cached=boxes;
            if(cached==null) boxes=cached=List.copyOf(super.toAabbs());
            return cached;
        }
    }

    public VoxelShape shape() { return shape; }
    public BlockState get(int i) { return palette[(int)(words[i/perWord]>>>((i%perWord)*bits)) & mask]; }
    public BlockState[] copy() {
        BlockState[] cells=new BlockState[SIZE];
        for(int i=0;i<SIZE;i++) cells[i]=get(i);
        return cells;
    }
    public CompoundTag save() {
        CompoundTag tag=new CompoundTag();
        ListTag types=new ListTag();
        for(int i=1;i<palette.length;i++) types.add(NbtUtils.writeBlockState(palette[i]));
        tag.put("palette",types);
        tag.putLongArray("cells",words.clone());
        return tag;
    }
    public static Carving load(CompoundTag tag) {
        var types=tag.getList("palette",Tag.TAG_COMPOUND);
        if(types.size()>256) return null;
        int bits=Math.max(1,32-Integer.numberOfLeadingZeros(types.size()));
        int perWord=64/bits, mask=(1<<bits)-1;
        long[] words=tag.getLongArray("cells");
        if(words.length!=(SIZE+perWord-1)/perWord) return null;
        BlockState[] lookup=new BlockState[types.size()+1];
        lookup[0]=AIR;
        for(int i=1;i<lookup.length;i++) {
            var state=NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(),types.getCompound(i-1));
            lookup[i]=state.getBlock() instanceof SlotBlock ? AIR : state;
        }
        BlockState[] cells=new BlockState[SIZE];
        for(int i=0;i<SIZE;i++) {
            int id=(int)(words[i/perWord]>>>((i%perWord)*bits)) & mask;
            if(id>=lookup.length) return null;
            cells[i]=lookup[id];
        }
        return new Carving(cells);
    }
}
