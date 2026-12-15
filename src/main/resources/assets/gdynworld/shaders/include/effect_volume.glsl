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
