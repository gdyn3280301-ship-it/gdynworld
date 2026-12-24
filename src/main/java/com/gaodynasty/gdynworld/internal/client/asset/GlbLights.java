package com.gaodynasty.gdynworld.internal.client.asset;

import com.gaodynasty.gdynworld.api.script.ScriptModel;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/** One render-thread queue, open only between sky and particles. Never retain entity references. */
public final class GlbLights {
    private GlbLights() {}
    public record Light(long key, Vec3 center, int color, float power, float radius, double distance) {}
    private static final Light[] selected=new Light[24];
    private static final Matrix4f base=new Matrix4f();
    private static final Matrix4f relative=new Matrix4f();
    private static Vec3 camera=Vec3.ZERO;
    private static int limit, count, owner;
    private static boolean open, valid;
    static float partial;

    public static void begin(Vec3 eye,int budget) {
        limit=Math.clamp(budget,0,selected.length);
        count=0;
        camera=eye;
        open=limit>0;
        valid=false;
    }

    public static int finish() {
        open=valid=false;
        int size=count;
        count=0;
        return size;
    }

    /** 白天太阳底下看不出灯光，屋里、夜里才明显：0.08～1。 */
    public static double dark(net.minecraft.client.multiplayer.ClientLevel level,Vec3 at,float partial) {
        double sky=level.getBrightness(net.minecraft.world.level.LightLayer.SKY,net.minecraft.core.BlockPos.containing(at))/15.0;
        return 1-.92*Math.clamp((sky*level.getSkyDarken(partial)-.2)/.8,0,1);
    }

    public static Light get(int i) { return selected[i]; }

    static boolean collecting() { return open; }

    static void before(int id,Matrix4f pose,float delta) {
        if(!open) return;
        owner=id;
        partial=delta;
        base.set(pose);
        valid=true;
    }

    static boolean wanted(int id) { return open && valid && owner==id; }

    static void capture(int id,Vec3 feet,Matrix4f pose,List<GlbModel.Part> parts,ScriptModel def,double time) {
        if(!wanted(id) || feet.distanceToSqr(camera)>32*32) return;
        base.invert(relative).mul(pose);
        var light=sample(((long)id<<32) ^ (def.id().hashCode()&0xffffffffL),feet,relative,parts,def,time,camera);
        if(light!=null) offer(light);
    }

    public static void offer(Light light) {
        if(!open || !Double.isFinite(light.distance)) return;
        for(int i=0;i<count;i++) if(selected[i].key==light.key) return;
        int at=count;
        while(at>0 && selected[at-1].distance>light.distance) {
            if(at<limit) selected[at]=selected[at-1];
            at--;
        }
        if(at<limit) {
            selected[at]=light;
            if(count<limit) count++;
        }
    }

    // Sample a few animated positions per material without forcing CPU skinning of a GPU mesh.
    static Light sample(long key,Vec3 feet,Matrix4f pose,List<GlbModel.Part> parts,ScriptModel def,
                        double seconds,Vec3 eye) {
        var center=new Vector3f();
        var point=new Vector3f();
        var skin=new Matrix4f();
        float total=0, peak=0, red=0, green=0, blue=0;
        for(var part:parts) {
            var mat=part.material();
            int rgb=mat.lightColor(def.materials().get(mat.name()),seconds);
            int r=rgb>>16&255,g=rgb>>8&255,b=rgb&255;
            float gain=Math.max(r,Math.max(g,b))/255f;
            if(gain<.02f) continue;
            float[] src=part.source();
            int n=src.length/8, taps=Math.min(12,n);
            for(int i=0;i<taps;i++) {
                int k=((2*i+1)*n/(2*taps))*8;
                part.transform(k,skin).transformPosition(point.set(src[k],src[k+1],src[k+2]));
                center.fma(gain/taps,point);
            }
            total+=gain;
            peak=Math.max(peak,gain);
            red+=r; green+=g; blue+=b;
        }
        if(total==0) return null;
        pose.transformPosition(center.div(total));
        if(!center.isFinite()) return null;
        Vec3 pos=feet.add(center.x,center.y,center.z);
        double distance=pos.distanceToSqr(eye);
        float fade=(float)Math.clamp((28-Math.sqrt(distance))/6,0,1);
        if(fade==0) return null;
        int color=0xff000000 | (Math.round(red/total)<<16) | (Math.round(green/total)<<8) | Math.round(blue/total);
        return new Light(key,pos,color,.68f*peak*fade,2.2f+.8f*peak,distance);
    }
}
