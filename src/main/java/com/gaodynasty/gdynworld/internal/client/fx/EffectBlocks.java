package com.gaodynasty.gdynworld.internal.client.fx;

import java.util.LinkedHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Render-thread local block masks. Each matrix element stores 2x2 columns of six bits. */
final class EffectBlocks {
    private record Grid(long tick, Matrix4f collision, Matrix4f opaque) {}
    private static final LinkedHashMap<BlockPos,Grid> grids=new LinkedHashMap<>(64,.75f,true);
    private static java.lang.ref.WeakReference<ClientLevel> world=new java.lang.ref.WeakReference<>(null);

    static void bind(ClientLevel level, Vec3 center, ShaderInstance shader, boolean light) {
        if(world.get()!=level) {
            grids.clear();
            world=new java.lang.ref.WeakReference<>(level);
        }
        BlockPos anchor=BlockPos.containing(center);
        Grid grid=grids.get(anchor);
        long now=level.getGameTime();
        if(grid==null || now<grid.tick || now-grid.tick>=4) {
            grid=sample(level,anchor,now);
            grids.put(anchor,grid);
            if(grids.size()>64) grids.pollFirstEntry();
        }
        shader.safeGetUniform("BlockMask").set(light?grid.opaque:grid.collision);
        shader.safeGetUniform("GridCenter").set((float)(center.x-anchor.getX()+4),
                (float)(center.y-anchor.getY()+3),(float)(center.z-anchor.getZ()+4));
    }

    private static Grid sample(ClientLevel level, BlockPos anchor, long now) {
        var cursor=new BlockPos.MutableBlockPos();
        float[] solid=new float[16],opaque=new float[16];
        for(int z=0;z<8;z++) for(int x=0;x<8;x++) {
            cursor.setWithOffset(anchor,x-4,0,z-4);
            if(!level.hasChunkAt(cursor)) continue;
            int index=(x>>1)*4+(z>>1);
            int shift=((x&1)+2*(z&1))*6;
            for(int y=0;y<6;y++) {
                cursor.setY(anchor.getY()+y-3);
                var state=level.getBlockState(cursor);
                if(state.isAir() || !state.isCollisionShapeFullBlock(level,cursor)) continue;
                int bit=1<<(shift+y);
                solid[index]+=bit;
                if(state.isSolidRender(level,cursor)) opaque[index]+=bit;
            }
        }
        return new Grid(now,new Matrix4f().set(solid),new Matrix4f().set(opaque));
    }
}