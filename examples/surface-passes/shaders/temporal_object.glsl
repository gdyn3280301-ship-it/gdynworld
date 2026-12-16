// Requires MotionTrack.bind, TemporalInput and a previous local vertex in world-oriented axes.
#moj_import "temporal_common.glsl"
uniform vec4 PreviousOrigin;
uniform mat4 PrevViewProjMat;

bool previousObject(vec3 oldLocal, out vec3 uvDepth) {
    uvDepth=vec3(0.0);
    if (TemporalInfo.x<0.5 || PreviousOrigin.w<0.5) return false;
    vec4 p=PrevViewProjMat*vec4(PreviousOrigin.xyz+oldLocal,1.0);
    if (!(p.w>0.0)) return false;
    uvDepth=p.xyz*(0.5/p.w)+0.5;
    return all(greaterThanEqual(uvDepth,vec3(0.0))) && all(lessThan(uvDepth,vec3(1.0)));
}
