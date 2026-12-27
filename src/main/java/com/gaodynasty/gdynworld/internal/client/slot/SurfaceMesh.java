package com.gaodynasty.gdynworld.internal.client.slot;

import com.gaodynasty.gdynworld.internal.slot.content.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.neoforged.neoforge.client.model.data.*;
import java.util.*;

/** Built on the chunk/model-data path. No world reads from the quad supplier. */
final class SurfaceMesh {
    static final ModelProperty<SurfaceMesh> KEY=new ModelProperty<>();
    private record Paint(TextureAtlasSprite sprite, int color, RenderType layer) {}
    private final Map<RenderType,List<BakedQuad>> layers=new IdentityHashMap<>();
    private final List<BakedQuad> all=new ArrayList<>();
    private final Map<BlockState,Paint[]> paints=new IdentityHashMap<>();
    private final RandomSource random=RandomSource.create(42);
    private BlockAndTintGetter level;
    private final BlockPos at;
    private final BakedModel base;
    private final BlockState host;
    final ChunkRenderTypeSet types;

    SurfaceMesh(BlockAndTintGetter level,BlockPos at,BlockState host,BakedModel base,
                SlotBlockEntity.Surface surface,BlockHull hull) {
        this.level=level; this.at=at; this.base=base; this.host=host;
        BlockState skin=surface==null ? null : surface.camo();
        if(surface!=null && surface.grid()!=null) carve(surface.grid(),skin);
        else if(hull!=null) hull(hull,skin);
        else {
            for(Direction d : Direction.values()) wrap(d,skin);
            wrap(null,skin);
        }
        types=ChunkRenderTypeSet.of(layers.keySet());
        this.level=null;
        paints.clear();
    }

    List<BakedQuad> quads(Direction side,RenderType layer) {
        if(side!=null) return List.of();
        return layer==null ? all : layers.getOrDefault(layer,List.of());
    }

    private Paint paint(BlockState material, Direction face) {
        BlockState s=material==null ? host : material;
        Paint[] cache=paints.computeIfAbsent(s,key->new Paint[6]);
        if(cache[face.ordinal()]!=null) return cache[face.ordinal()];
        var mc=Minecraft.getInstance();
        BakedModel model=s==host ? base : mc.getBlockRenderer().getBlockModel(s);
        RenderType layer=RenderType.solid();
        for(var type:model.getRenderTypes(s,random,ModelData.EMPTY)) { layer=type; break; }
        random.setSeed(s.getSeed(at));
        var q=model.getQuads(s,face,random,ModelData.EMPTY,layer);
        TextureAtlasSprite sprite=q.isEmpty()?model.getParticleIcon(ModelData.EMPTY):q.getFirst().getSprite();
        int tint=q.isEmpty()?-1:q.getFirst().getTintIndex();
        int rgb=tint<0 ? -1 : mc.getBlockColors().getColor(s,level,at,tint);
        int abgr=0xff000000 | (rgb&255)<<16 | (rgb&65280) | (rgb>>16&255);
        return cache[face.ordinal()]=new Paint(sprite,abgr,layer);
    }

    private void add(int[] vertices,Direction face,Paint paint,boolean shade) {
        var quad=new BakedQuad(vertices,-1,face,paint.sprite,shade);
        all.add(quad);
        layers.computeIfAbsent(paint.layer,k->new ArrayList<>()).add(quad);
    }

    private void wrap(Direction side,BlockState skin) {
        for(var q:base.getQuads(host,side,random,ModelData.EMPTY,null)) {
            var paint=paint(skin,q.getDirection());
            var old=q.getSprite();
            int[] data=q.getVertices().clone();
            for(int i=0;i<data.length;i+=data.length/4) {
                data[i+3]=paint.color;
                data[i+4]=Float.floatToRawIntBits(paint.sprite.getU(old.getUOffset(Float.intBitsToFloat(data[i+4]))));
                data[i+5]=Float.floatToRawIntBits(paint.sprite.getV(old.getVOffset(Float.intBitsToFloat(data[i+5]))));
            }
            add(data,q.getDirection(),paint,q.isShade());
        }
    }

    private void hull(BlockHull hull,BlockState skin) {
        float[] planes=hull.form.facePlanes();
        for(int i=0;i<hull.form.faceCount();i++) {
            int[] ring=hull.form.loop(i);
            Vec3 n=new Vec3(planes[4*i],planes[4*i+1],planes[4*i+2]);
            Direction d=Direction.getNearest(n.x,n.y,n.z);
            Paint p=paint(skin,d);
            for(int k=1;k+1<ring.length;k++) {
                Vec3 a=hull.points.get(ring[0]), b=hull.points.get(ring[k]), c=hull.points.get(ring[k+1]);
                quad(p,d,n,a,b,c,c);
            }
        }
    }

    private static int cell(int axis,int depth,int u,int v) {
        return switch(axis) {
            case 0 -> depth | u<<8 | v<<4;
            case 1 -> v | depth<<8 | u<<4;
            default -> u | v<<8 | depth<<4;
        };
    }

    private static Vec3 point(int axis,int depth,int u,int v) {
        return switch(axis) {
            case 0 -> new Vec3(depth,u,v).scale(1.0/16);
            case 1 -> new Vec3(v,depth,u).scale(1.0/16);
            default -> new Vec3(u,v,depth).scale(1.0/16);
        };
    }

    private void carve(Carving grid,BlockState skin) {
        BlockState[] mask=new BlockState[256];
        for(Direction d:Direction.values()) {
            int axis=d.getAxis().ordinal(), step=d.getAxisDirection().getStep();
            Vec3 n=Vec3.atLowerCornerOf(d.getNormal());
            for(int depth=0;depth<16;depth++) {
                int next=depth+step;
                for(int j=0;j<256;j++) {
                    int u=j&15,v=j>>4;
                    BlockState s=grid.get(cell(axis,depth,u,v));
                    if(s.isAir()) continue;
                    if(next>=0 && next<16) {
                        BlockState other=grid.get(cell(axis,next,u,v));
                        if(!other.isAir() && (skin!=null || other==s || other.canOcclude())) continue;
                    }
                    mask[j]=skin==null?s:skin;
                }
                for(int j=0;j<256;j++) {
                    var s=mask[j];
                    if(s==null) continue;
                    int u=j&15,v=j>>4,w=1,h=1;
                    while(u+w<16 && mask[j+w]==s) w++;
                    rows: while(v+h<16) {
                        for(int x=0;x<w;x++) if(mask[j+16*h+x]!=s) break rows;
                        h++;
                    }
                    for(int y=0;y<h;y++) Arrays.fill(mask,j+16*y,j+16*y+w,null);
                    int k=depth+(step>0?1:0);
                    Vec3 a=point(axis,k,u,v),b=point(axis,k,u+w,v),c=point(axis,k,u+w,v+h),e=point(axis,k,u,v+h);
                    quad(paint(s,d),d,n,a,step>0?b:e,c,step>0?e:b);
                }
            }
        }
    }

    private void quad(Paint p,Direction face,Vec3 n,Vec3 a,Vec3 b,Vec3 c,Vec3 d) {
        int[] data=new int[32];
        int packed=(Math.round((float)n.x*127)&255) | (Math.round((float)n.y*127)&255)<<8 | (Math.round((float)n.z*127)&255)<<16;
        int i=0;
        for(Vec3 point:new Vec3[]{a,b,c,d}) {
            data[i++]=Float.floatToRawIntBits((float)point.x);
            data[i++]=Float.floatToRawIntBits((float)point.y);
            data[i++]=Float.floatToRawIntBits((float)point.z);
            data[i++]=p.color;
            double u=switch(face) {case EAST -> 1-point.z; case WEST -> point.z; case NORTH -> 1-point.x; default -> point.x;};
            double v=switch(face) {case UP -> point.z; case DOWN -> 1-point.z; default -> 1-point.y;};
            data[i++]=Float.floatToRawIntBits(p.sprite.getU((float)u));
            data[i++]=Float.floatToRawIntBits(p.sprite.getV((float)v));
            data[i++]=0;
            data[i++]=packed;
        }
        add(data,face,p,true);
    }
}
