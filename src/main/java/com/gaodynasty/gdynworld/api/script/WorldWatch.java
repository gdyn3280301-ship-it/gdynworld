package com.gaodynasty.gdynworld.api.script;

import com.gaodynasty.gdynworld.internal.concurrent.BlockSignals;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import java.util.function.*;

/** Owner thread only. World coordinates in blocks, or local storage positions in a space level.
 * Watch writes at tick end, once per position. Loading a chunk is not a block write. */
public final class WorldWatch {
    private WorldWatch() {}
    public static Subscription onChange(Level level,AABB bounds,Consumer<BlockPos> callback) {
        return BlockSignals.of(level).on(bounds,callback);
    }
    public static Subscription onChange(Level level,ChunkPos chunk,Consumer<BlockPos> callback) {
        int x=chunk.getMinBlockX(),z=chunk.getMinBlockZ();
        return onChange(level,new AABB(x,level.getMinBuildHeight(),z,x+16,level.getMaxBuildHeight(),z+16),callback);
    }

    /** Pure state predicate, loaded chunks only. Visitor receives immutable positions. */
    public static int findInSections(Level level,BlockPos center,int chunkRadius,Predicate<BlockState> match,
                                     BiConsumer<BlockPos,BlockState> visitor) {
        if (chunkRadius<0 || chunkRadius>64) throw new IllegalArgumentException("Expected radius in 0..64 chunks");
        int x=center.getX()>>4,z=center.getZ()>>4;
        return findInSections(level,new AABB((x-chunkRadius)*16,level.getMinBuildHeight(),(z-chunkRadius)*16,
                (x+chunkRadius+1)*16,level.getMaxBuildHeight(),(z+chunkRadius+1)*16),match,visitor);
    }
    public static int findInSections(Level level,AABB box,Predicate<BlockState> match,BiConsumer<BlockPos,BlockState> visitor) {
        if (!(box.getXsize()<=2064 && box.getZsize()<=2064)) throw new IllegalArgumentException("Scan in smaller regions");
        int x0=(int)Math.ceil(box.minX-.5), x1=(int)Math.ceil(box.maxX-.5);
        int z0=(int)Math.ceil(box.minZ-.5), z1=(int)Math.ceil(box.maxZ-.5);
        int y0=Math.max(level.getMinBuildHeight(),(int)Math.ceil(box.minY-.5));
        int y1=Math.min(level.getMaxBuildHeight(),(int)Math.ceil(box.maxY-.5));
        int count=0;
        if (x1<=x0 || y1<=y0 || z1<=z0) return 0;
        for(int cx=x0>>4;cx<=((x1-1)>>4);cx++) for(int cz=z0>>4;cz<=((z1-1)>>4);cz++) {
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            if (chunk==null) continue;
            for(int sy=y0>>4;sy<=((y1-1)>>4);sy++) {
                var section=chunk.getSections()[sy-level.getMinSection()];
                if (section==null || !section.maybeHas(match)) continue;
                for(int y=Math.max(y0,sy*16);y<Math.min(y1,sy*16+16);y++)
                    for(int z=Math.max(z0,cz*16);z<Math.min(z1,cz*16+16);z++)
                        for(int x=Math.max(x0,cx*16);x<Math.min(x1,cx*16+16);x++) {
                            var state=section.getBlockState(x&15,y&15,z&15);
                            if (match.test(state)) { visitor.accept(new BlockPos(x,y,z),state); count++; }
                        }
            }
        }
        return count;
    }
}
