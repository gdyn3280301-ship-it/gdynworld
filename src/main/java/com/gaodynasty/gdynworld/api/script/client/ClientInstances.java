package com.gaodynasty.gdynworld.api.script.client;

import com.gaodynasty.gdynworld.internal.client.fx.InstancePass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import java.util.*;

/** Client-thread retained triangle batches. Use build(this) from ClientScript.init().
 * Draw once per desired world pass. One origin per local group preserves world-coordinate precision. */
public final class ClientInstances {
    private ClientInstances() {}
    public static Builder create(String standaloneModel) {
        return new Builder(ResourceLocation.parse(standaloneModel),null);
    }
    public static Builder create(Mesh mesh) {
        if (mesh.vertices()==0 || mesh.vertices()%3!=0) throw new IllegalArgumentException("Expected triangles");
        return new Builder(null,Arrays.copyOf(mesh.raw(),mesh.vertices()*6));
    }
    public static final class Builder {
        private final ResourceLocation model;
        private final float[] mesh;
        private ResourceLocation shader=ResourceLocation.parse("gdynworld:instances"), texture,animation;
        private int slots=2;
        private Builder(ResourceLocation model,float[] mesh) { this.model=model; this.mesh=mesh; }
        public Builder shader(String key) { shader=ResourceLocation.parse(key); return this; }
        public Builder texture(String key) { texture=ResourceLocation.parse(key); return this; }
        /** Optional VAT sampler. The shader owns frame selection, decoding and vertex indexing. */
        public Builder animationTexture(String key) { animation=ResourceLocation.parse(key); return this; }
        public Builder floatsPerInstance(int n) {
            if (n<0 || n>16 || n%4!=0) throw new IllegalArgumentException("Expected 0..4 vec4 slots");
            slots=n/4;
            return this;
        }
        public Batch build(ClientScript owner) { return owner.own(build()); }
        /** Addons must close an unowned batch on world change or unload. */
        public Batch build() { return new Batch(this); }
    }

    public static final class Batch implements AutoCloseable {
        private final InstancePass pass;
        private final int stride;
        private final BitSet dirty=new BitSet();
        private final ArrayList<Handle> rows=new ArrayList<>();
        private float[] data;
        private Vec3 origin;
        private boolean closed;
        private Batch(Builder b) {
            stride=24+4*b.slots;
            data=new float[16*stride];
            pass=new InstancePass(b.model,b.mesh,b.texture,b.animation,b.shader,b.slots);
        }
        public int size() { return rows.size(); }
        public Handle add(double x,double y,double z) {
            var level=Minecraft.getInstance().level;
            return add(x,y,z,level==null ? 0 : LevelRenderer.getLightColor(level,BlockPos.containing(x,y,z)));
        }
        public Handle add(double x,double y,double z,int packedLight) {
            if (closed) throw new IllegalStateException("Closed batch");
            int i=size(), off=i*stride;
            if (off==data.length) data=Arrays.copyOf(data,Math.multiplyExact(data.length,2));
            if (i==0) origin=new Vec3(x,y,z);
            Arrays.fill(data,off,off+stride,0);
            data[off]=data[off+5]=data[off+10]=data[off+15]=1;
            Arrays.fill(data,off+20,off+24,1);
            Handle h=new Handle(this,i);
            rows.add(h);
            dirty.set(i);
            return h.position(x,y,z).light(packedLight);
        }
        public void clear() {
            for (Handle h:rows) h.index=-1;
            rows.clear();
            dirty.clear();
            origin=null;
        }
        public boolean draw(WorldDraw draw,Runnable fallback) {
            return draw(draw.camera(),null,(System.nanoTime()*1e-9)%4096,fallback);
        }
        /** viewProjection maps camera-relative positions to clip space. Null uses the main view. */
        public boolean draw(Vec3 camera,Matrix4fc viewProjection,double seconds,Runnable fallback) {
            if (closed) throw new IllegalStateException("Closed batch");
            if (rows.isEmpty()) return true;
            if (pass.draw(camera,origin,viewProjection,(float)seconds,data,dirty,size())) return true;
            fallback.run();
            return false;
        }
        @Override public void close() {
            if (closed) return;
            closed=true;
            clear();
            data=null;
            pass.close();
        }
    }

    public static final class Handle implements AutoCloseable {
        private final Batch batch;
        private int index;
        private Handle(Batch batch,int index) { this.batch=batch; this.index=index; }
        private void put(int i,float value) {
            if (index<0) throw new IllegalStateException("Removed instance");
            int at=index*batch.stride+i;
            if (batch.data[at]!=value) { batch.data[at]=value; batch.dirty.set(index); }
        }
        public Handle position(double x,double y,double z) {
            Vec3 base=batch.origin;
            if (index<0) throw new IllegalStateException("Removed instance");
            put(16,(float)(x-base.x)); put(17,(float)(y-base.y)); put(18,(float)(z-base.z));
            return this;
        }
        /** Local matrix, applied before the independent world position. */
        public Handle transform(Matrix4fc m) {
            put(0,m.m00()); put(1,m.m01()); put(2,m.m02()); put(3,m.m03());
            put(4,m.m10()); put(5,m.m11()); put(6,m.m12()); put(7,m.m13());
            put(8,m.m20()); put(9,m.m21()); put(10,m.m22()); put(11,m.m23());
            put(12,m.m30()); put(13,m.m31()); put(14,m.m32()); put(15,m.m33());
            return this;
        }
        public Handle light(int packed) {
            put(19,(packed>>4&15)+16*(packed>>20&15)); return this;
        }
        public Handle color(int argb) {
            put(20,((argb>>>16)&255)/255f); put(21,((argb>>>8)&255)/255f);
            put(22,(argb&255)/255f); put(23,(argb>>>24)/255f);
            return this;
        }
        public Handle data(int slot,float a,float b,float c,float d) {
            Objects.checkIndex(slot,(batch.stride-24)/4);
            int at=24+4*slot;
            put(at,a); put(at+1,b); put(at+2,c); put(at+3,d);
            return this;
        }
        public void remove() { close(); }
        @Override public void close() {
            if (index<0) return;
            int last=batch.size()-1;
            Handle tail=batch.rows.remove(last);
            if (last==0) batch.origin=null;
            batch.dirty.clear(last);
            if (index!=last) {
                batch.rows.set(index,tail);
                tail.index=index;
                System.arraycopy(batch.data,last*batch.stride,batch.data,index*batch.stride,batch.stride);
                batch.dirty.set(index);
            }
            index=-1;
        }
    }
}
