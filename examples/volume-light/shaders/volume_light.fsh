#version 150
#moj_import <gdynworld:effect_depth.glsl>
#moj_import <gdynworld:effect_volume.glsl>
uniform vec3 Axis;
uniform vec4 Profile;

// Tighten the sphere interval to an enclosing finite cylinder before sampling.
// Small radii on long beams should not fall between two steps.
bool clipCylinder(vec3 p,vec3 ray,float halfLength,float radius,inout vec2 interval) {
    float h=dot(p,Axis), v=dot(ray,Axis);
    if(abs(v)<1e-6) {
        if(abs(h)>halfLength) return false;
    } else {
        vec2 caps=(vec2(-halfLength,halfLength)-h)/v;
        interval.x=max(interval.x,min(caps.x,caps.y));
        interval.y=min(interval.y,max(caps.x,caps.y));
    }
    vec3 q=p-Axis*h, d=ray-Axis*v;
    float a=dot(d,d), b=dot(q,d), c=dot(q,q)-radius*radius;
    if(a<1e-10) {
        if(c>0.0) return false;
    } else {
        float disc=b*b-a*c;
        if(disc<=0.0) return false;
        vec2 sides=(-b+vec2(-1,1)*sqrt(disc))/a;
        interval.x=max(interval.x,sides.x);
        interval.y=min(interval.y,sides.y);
    }
    return interval.y>interval.x;
}

void main() {
    vec3 p, ray;
    float span,entry;
    if(Params.x==0.0 || !segment(p,ray,span,entry)) discard;
    p*=EffectRadius;
    vec2 interval=vec2(0,span*EffectRadius);
    if(!clipCylinder(p,ray,Profile.x*.5,max(Profile.y,Profile.z),interval)) discard;
    int count=clamp(StepLimit,4,24);
    float stepSize=(interval.y-interval.x)/float(count);
    p+=ray*(interval.x+stepSize*.5);
    float density=0.0;
    for(int i=0;i<count;i++,p+=ray*stepSize) {
        float along=dot(p,Axis);
        float t=clamp(along/Profile.x+.5,0.0,1.0);
        float width=mix(Profile.y,Profile.z,t);
        float radial=length(p-Axis*along)/max(width,.0001);
        if(radial>=1.0) continue;
        float edge=1.0-smoothstep(1.0-max(Profile.w,.001),1.0,radial);
        float textureGain=1.0;
        if(Params.z>0.0) {
            vec3 q=p-Axis*(Time*Params.w);
            textureGain=mix(1.0,2.0*value3(q*1.7),Params.z);
        }
        density+=edge*textureGain*stepSize;
    }
    // A signed phase parameter selects forward or backward scattering independently of flow.
    float g=Params.y;
    float phase=(1.0-g*g)/pow(max(.01,1.0+g*g-2.0*g*dot(Axis,-ray)),1.5);
    float opacity=1.0-exp(-density*abs(Params.x)*(Params.x>0.0?phase:1.0));
    fragColor=vec4(Params.x>0.0?vertexColor.rgb:vec3(0),opacity*vertexColor.a*lifetime());
}
