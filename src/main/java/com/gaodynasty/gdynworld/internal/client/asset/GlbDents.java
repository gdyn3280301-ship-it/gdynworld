package com.gaodynasty.gdynworld.internal.client.asset;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 正在画的这个 GLB 身上的坑（渲染线程，{@code WorldDraw.dents} 设、画完清）。坐标是文件自己的坐标、静止姿势；
 * 每个坑把附近的顶点推开「方向 × 深度 × (1-(d/r)²)²」，法线跟着变；往里的那一侧衰减得更快，薄壳子的背面不会一起被推。显卡（glb_skin.vsh）和这里算法一样。
 */
public final class GlbDents {
    public static final int MOST=8,SIZE=8;
    private static final float BEHIND=1.8f;
    private static float[] data=new float[0];
    private static int count;
    private static final Matrix4f NORMALS=new Matrix4f();
    private static final Vector3f P=new Vector3f(),N=new Vector3f(),SUM=new Vector3f();

    public static void set(float[] dents) {
        data=dents;
        count=dents==null?0:Math.min(MOST,dents.length/SIZE);
    }
    public static void clear() { count=0; }
    static int count() { return count; }

    /** 第 k 个 4×4：两个坑，每个两列（中心+半径、方向×深度）。 */
    static Matrix4f pack(int k,Matrix4f out) {
        float[] v=new float[16];
        for(int i=k*2;i<Math.min(count,k*2+2);i++) {
            int s=i*SIZE,o=(i-k*2)*8;
            System.arraycopy(data,s,v,o,4);
            for(int a=0;a<3;a++) v[o+4+a]=data[s+4+a]*data[s+7];
        }
        return out.set(v);
    }

    /** 顶点数组（每顶点 8 个数）按坑变形后的一份。{@code space}：顶点自己的坐标 → 文件坐标。 */
    static float[] carve(float[] source,Matrix4f space) {
        float[] out=source.clone();
        var back=new Matrix4f(space).invert();
        space.normal(NORMALS);
        for(int k=0;k<out.length;k+=SIZE) {
            space.transformPosition(P.set(out[k],out[k+1],out[k+2]));
            NORMALS.transformDirection(N.set(out[k+5],out[k+6],out[k+7])).normalize();
            SUM.zero();
            boolean hit=false;
            for(int i=0;i<count;i++) {
                int s=i*SIZE;
                float r=data[s+3],depth=data[s+7];
                float x=P.x-data[s],y=P.y-data[s+1],z=P.z-data[s+2];
                float along=x*data[s+4]+y*data[s+5]+z*data[s+6],behind=BEHIND*Math.max(0,along);
                float f=1-(x*x+y*y+z*z+behind*along)/(r*r);
                if(!(r>0 && f>0)) continue;
                hit=true;
                float dx=data[s+4]*depth,dy=data[s+5]*depth,dz=data[s+6]*depth;
                SUM.add(dx*f*f,dy*f*f,dz*f*f);
                float g=-4*f/(r*r);
                x+=behind*data[s+4]; y+=behind*data[s+5]; z+=behind*data[s+6];
                float a=(N.x*dx+N.y*dy+N.z*dz)/Math.max(.2f,1+g*(x*dx+y*dy+z*dz));
                N.sub(x*g*a,y*g*a,z*g*a);
            }
            if(!hit) continue;
            back.transformPosition(P.add(SUM));
            // 法线变回去要乘 space 的转置
            float nx=space.m00()*N.x+space.m01()*N.y+space.m02()*N.z;
            float ny=space.m10()*N.x+space.m11()*N.y+space.m12()*N.z;
            float nz=space.m20()*N.x+space.m21()*N.y+space.m22()*N.z;
            float l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
            out[k]=P.x; out[k+1]=P.y; out[k+2]=P.z;
            if(l>1e-6f) { out[k+5]=nx/l; out[k+6]=ny/l; out[k+7]=nz/l; }
        }
        return out;
    }

    private GlbDents() {}
}
