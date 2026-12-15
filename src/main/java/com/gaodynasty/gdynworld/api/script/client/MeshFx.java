package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.api.script.Shaders;
import net.minecraft.world.phys.Vec3;

/** Per-frame triangle batch. All positions are relative to origin so far-world vertices stay precise. */
public final class MeshFx {
    private final Mesh batch=new Mesh();
    private final Vec3 origin;
    private final int limit;

    public MeshFx(Vec3 origin,int triangles) {
        this.origin=origin;
        limit=Math.clamp(triangles,0,16384)*3;
    }

    public int triangles() { return batch.vertices()/3; }

    /** Append a mesh particle without changing its template. Color multiplies vertex RGBA. */
    public boolean particle(Mesh shape,Vec3 at,double scale,int argb) {
        if(shape.count==0 || shape.count%3!=0 || shape.count>limit-batch.count
                || !Double.isFinite(scale)) return false;
        Vec3 p=at.subtract(origin);
        for(int i=0;i<shape.count*6;i+=6) {
            float[] d=shape.data;
            int src=Float.floatToRawIntBits(d[i+5]), color=0;
            for(int shift=0;shift<=24;shift+=8)
                color|=((src>>>shift&255)*(argb>>>shift&255)/255)<<shift;
            batch.vertex(p.x+d[i]*scale,p.y+d[i+1]*scale,p.z+d[i+2]*scale,d[i+3],d[i+4],color);
        }
        return true;
    }

    /** Quad axes are half extents. Frames run left to right then top to bottom. */
    public boolean frame(Vec3 center,Vec3 right,Vec3 up,int cols,int rows,int frame,int argb) {
        if(cols<1 || rows<1 || cols>4096 || rows>4096 || frame<0 || frame>=cols*rows
                || limit-batch.count<6) return false;
        Vec3 p=center.subtract(origin);
        Vec3 a=p.subtract(right).add(up), b=p.subtract(right).subtract(up);
        Vec3 c=p.add(right).subtract(up), d=p.add(right).add(up);
        float u=(float)(frame%cols)/cols, v=(float)(frame/cols)/rows;
        float x=u+1f/cols, y=v+1f/rows;
        batch.triangle(a,u,v,b,u,y,c,x,y,argb).triangle(a,u,v,c,x,y,d,x,v,argb);
        return true;
    }

    public void draw(WorldDraw draw) {
        draw.shaderMesh("gdynworld:mesh_color",batch,origin,Shaders.ground(1));
    }

    public void drawAtlas(WorldDraw draw,String image) {
        draw.shaderMesh("gdynworld:mesh_atlas",batch,origin,Shaders.ground(1).texture("Atlas",image));
    }

    /** RGB offset PNG, one vertex per column, one frame per row. Pass fractional frame for interpolation. */
    public static void vat(WorldDraw draw,Mesh shape,Vec3 origin,String image,float frame,float extent) {
        if(shape.count>4096 || shape.count%3!=0 || !Float.isFinite(frame) || !Float.isFinite(extent)
                || extent<0) throw new IllegalArgumentException("Invalid VAT mesh or playback parameters");
        draw.shaderMesh("gdynworld:mesh_vat",shape,origin,Shaders.ground(1)
                .texture("Offsets",image).uniform("Playback",frame,extent));
    }
}
