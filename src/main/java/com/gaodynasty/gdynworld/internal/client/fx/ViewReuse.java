package com.gaodynasty.gdynworld.internal.client.fx;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** One completed terrain pass. Never move the cached origin when reusing a shadow map. */
final class ViewReuse {
    private final Matrix4f transform=new Matrix4f();
    private final Vector3f direction=new Vector3f();
    private Object area;
    private long rendered;
    private double x,y,z;

    void store(Object area,long now,double x,double y,double z,Matrix4f matrix,Vector3f sun) {
        this.area=area;
        rendered=now;
        this.x=x;
        this.y=y;
        this.z=z;
        transform.set(matrix);
        if(sun!=null) direction.set(sun);
    }

    boolean reuse(Object current,long now,double px,double py,double pz,Matrix4f matrix,Vector3f sun) {
        long limit=sun==null?50_000_000L:RenderProfile.budget.shadowAge();
        if(area==null || area!=current || now-rendered<0 || now-rendered>=limit) return false;
        double dx=px-x,dy=py-y,dz=pz-z;
        if(sun==null) return dx==0 && dy==0 && dz==0 && transform.equals(matrix);
        if(dx*dx+dy*dy+dz*dz>0.25 || direction.distanceSquared(sun)>0.00000025f) return false;
        // Receiver positions use the current eye; the depth texture uses the original eye.
        matrix.set(transform).translate((float)dx,(float)dy,(float)dz);
        return true;
    }

    void clear() { area=null; }
}
