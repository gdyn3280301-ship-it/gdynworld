// Normalized sphere coordinates keep texture scale independent of the emitter's radius.
uniform mat4 InvViewMat;
uniform vec3 Center;
uniform float EffectRadius;
uniform int StepLimit;
uniform float Time;
uniform vec4 Params;
in vec4 vertexColor;
out vec4 fragColor;

// Eight corners of the lattice, interpolated in emitter space. No frame-random jitter.
vec4 lattice(vec4 seed) {
    vec4 x=fract(seed*0.1031);
    x*=x+33.33;
    return fract(x*(x+x));
}

float value3(vec3 p) {
    vec3 cell=floor(p), w=fract(p);
    w=w*w*(3.0-2.0*w);
    vec4 base=vec4(dot(cell,vec3(1.0,57.0,113.0)))+vec4(0,1,57,58);
    vec4 plane=mix(lattice(base),lattice(base+113.0),w.z);
    return mix(mix(plane.x,plane.y,w.x),mix(plane.z,plane.w,w.x),w.y);
}

// Clip a perspective ray to both the sphere and the first opaque surface.
bool segment(out vec3 start,out vec3 ray,out float span,out float entry) {
    if(EffectRadius<=0.001) return false;
    // Bobbing and hurt tilt may include translation in the projection. Reconstruct
    // two points on the ray instead of assuming view-space zero is its origin.
    vec3 nearPoint=viewPosition(0.0);
    vec3 origin=(InvViewMat*vec4(nearPoint,1.0)).xyz;
    vec3 center=Center-origin;
    ray=normalize(mat3(InvViewMat)*(viewPosition(0.95)-nearPoint));
    float along=dot(ray,center);
    vec3 perpendicular=center-along*ray;
    float h2=EffectRadius*EffectRadius-dot(perpendicular,perpendicular);
    if(h2<=0.0) return false;
    float h=sqrt(h2);
    entry=max(0.0,along-h);
    float exitAt=along+h;
    float depth=sceneDepth();
    if(depth<1.0) exitAt=min(exitAt,length(viewPosition(depth)-nearPoint));
    if(exitAt<=entry) return false;
    start=(ray*entry-center)/EffectRadius;
    span=(exitAt-entry)/EffectRadius;
    return true;
}

void main() {
    vec3 start,ray;
    float span,entry;
    if(!segment(start,ray,span,entry)) discard;
    int count=clamp(StepLimit,4,24);
    float stepSize=span/float(count);
    float density=Params.x>0.0?min(Params.x,12.0):2.2;
    float frequency=Params.y>0.0?clamp(Params.y,0.25,6.0):2.5;
    float time=Time*(Params.z!=0.0?clamp(Params.z,-4.0,4.0):0.45);
    vec3 p=start+ray*(stepSize*0.5);
    float transmission=1.0, light=0.0;
    for(int i=0;i<count;i++,p+=ray*stepSize) {
        float r2=dot(p,p);
        vec3 q=p*frequency;
        q.y-=time;
#ifdef ENERGY_FIELD
        float angle=p.y*2.2+time;
        float c=cos(angle),s=sin(angle);
        q.xz=mat2(c,s,-s,c)*q.xz;
        float n=value3(q);
        float strand=1.0-smoothstep(0.0,0.19,abs(n-0.5));
        float material=(0.10+strand*strand)*(0.35+0.65*r2);
        float radiance=0.35+1.45*strand;
#else
        q.x+=time*0.31;
        float n=value3(q);
        float material=smoothstep(0.12,0.83,n);
        float radiance=0.72+0.24*p.y+0.16*n;
#endif
        float edge=1.0-smoothstep(0.24,1.0,r2+0.36*(n-0.5));
        float opacity=1.0-exp(-density*material*edge*stepSize);
        light+=transmission*opacity*radiance;
        transmission*=1.0-opacity;
        if(transmission<0.01) break;
    }
    float alpha=1.0-transmission;
    if(alpha<0.002) discard;
    vec3 color=vertexColor.rgb*(light/alpha);
#ifdef ENERGY_FIELD
    float pixels=clamp(Params.w,0.0,12.0);
    if(pixels>0.0) {
        vec2 size=vec2(textureSize(SceneSampler,0));
        vec2 offset=vec2(sin(time+light*8.0),cos(time*1.2+light*6.0))*pixels*alpha;
        vec2 at=clamp(gl_FragCoord.xy+offset,vec2(0.5),size-0.5);
        float z=texelFetch(DepthSampler,ivec2(at),0).r;
        if(z>=1.0 || length(viewPosition(at,z)-viewPosition(at,0.0))>=entry)
            color=mix(color,texture(SceneSampler,at/size).rgb+color*0.65,0.45*smoothstep(0.0,2.0,pixels));
    }
#endif
    fragColor=vec4(color,alpha*vertexColor.a*lifetime());
}
