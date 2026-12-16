package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.LinkedHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Render-thread local block masks. Each matrix element stores 2x2 columns of six bits. */
final class EffectBlocks {
    private record Grid(long tick, Matrix4f collision, Matrix4f opaque, int[] cells, int[] lights) {}
    record Snapshot(int[] cells, float x, float y, float z, int[] lights, int skyDarken) {
        Snapshot(int[] cells, float x, float y, float z) { this(cells,x,y,z,null,0); }
    }
    private static final LinkedHashMap<BlockPos,Grid> grids=new LinkedHashMap<>(64,.75f,true);
    private static java.lang.ref.WeakReference<ClientLevel> world=new java.lang.ref.WeakReference<>(null);

    private static Grid lookup(ClientLevel level, BlockPos anchor, boolean environment, boolean lighting) {
        if(world.get()!=level) {
            grids.clear();
            world=new java.lang.ref.WeakReference<>(level);
        }
        Grid grid=grids.get(anchor);
        long now=level.getGameTime();
        if(grid==null || now<grid.tick || now-grid.tick>=4 || environment && grid.cells==null
                || lighting && grid.lights==null) {
            grid=sample(level,anchor,now,environment,lighting);
            grids.put(anchor,grid);
            if(grids.size()>64) grids.pollFirstEntry();
        }
        return grid;
    }

    static Snapshot snapshot(ClientLevel level, Vec3 center, boolean lighting) {
        BlockPos anchor=BlockPos.containing(center);
        Grid grid=lookup(level,anchor,true,lighting);
        return new Snapshot(grid.cells,(float)(center.x-anchor.getX()+4),
                (float)(center.y-anchor.getY()+3),(float)(center.z-anchor.getZ()+4),
                grid.lights,lighting ? level.getSkyDarken() : 0);
    }

    static void bind(ClientLevel level, Vec3 center, ShaderInstance shader, boolean light) {
        BlockPos anchor=BlockPos.containing(center);
        Grid grid=lookup(level,anchor,false,false);
        shader.safeGetUniform("BlockMask").set(light?grid.opaque:grid.collision);
        shader.safeGetUniform("GridCenter").set((float)(center.x-anchor.getX()+4),
                (float)(center.y-anchor.getY()+3),(float)(center.z-anchor.getZ()+4));
    }

    // Two 16-bit records per word. Zero means unavailable, including unloaded chunks.
    static void put(int[] cells,int x,int y,int z,boolean solid,boolean opaque,int medium,float height) {
        int i=(z*8+x)*6+y;
        int bits=1 | (solid?2:0) | (opaque?4:0) | (medium<<3)
                | (Math.round(Math.clamp(height,0f,1f)*255)<<5);
        cells[i>>1] |= bits<<((i&1)*16);
    }

    static void putLight(int[] lights,int x,int y,int z,int block,int sky) {
        int i=(z*8+x)*6+y;
        lights[i>>2] |= (block | sky<<4)<<((i&3)*8);
    }

    private static Grid sample(ClientLevel level, BlockPos anchor, long now, boolean environment, boolean lighting) {
        var cursor=new BlockPos.MutableBlockPos();
        int[] cells=environment?new int[192]:null;
        int[] lights=lighting?new int[96]:null;
        float[] solid=new float[16],opaque=new float[16];
        for(int z=0;z<8;z++) for(int x=0;x<8;x++) {
            cursor.setWithOffset(anchor,x-4,0,z-4);
            if(!level.hasChunkAt(cursor)) continue;
            int index=(x>>1)*4+(z>>1);
            int shift=((x&1)+2*(z&1))*6;
            for(int y=0;y<6;y++) {
                cursor.setY(anchor.getY()+y-3);
                var state=level.getBlockState(cursor);
                boolean full=!state.isAir() && state.isCollisionShapeFullBlock(level,cursor);
                boolean dark=full && state.isSolidRender(level,cursor);
                if(cells!=null && !level.isOutsideBuildHeight(cursor)) {
                    var fluid=state.getFluidState();
                    int medium=fluid.isEmpty()?0:fluid.is(FluidTags.WATER)?1:fluid.is(FluidTags.LAVA)?2:3;
                    put(cells,x,y,z,full,dark,medium,medium==0?0:fluid.getHeight(level,cursor));
                    if(lighting) putLight(lights,x,y,z,level.getBrightness(LightLayer.BLOCK,cursor),
                            level.getBrightness(LightLayer.SKY,cursor));
                }
                if(!full) continue;
                int bit=1<<(shift+y);
                solid[index]+=bit;
                if(dark) opaque[index]+=bit;
            }
        }
        return new Grid(now,new Matrix4f().set(solid),new Matrix4f().set(opaque),cells,lights);
    }
}
