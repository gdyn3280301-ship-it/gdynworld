uniform vec4 TemporalInfo;
uniform mat4 ClipToPrevious;

// Coordinates are normalized to [0,1], with bottom-left origin and device depth in z.
bool previousSurface(vec2 uv, float depth, out vec3 previous) {
    previous=vec3(uv,depth);
    if (TemporalInfo.x<0.5 || depth>=1.0) return false;
    vec4 p=ClipToPrevious*vec4(vec3(uv,depth)*2.0-1.0,1.0);
    if (!(p.w>0.0)) return false;
    previous=p.xyz*(0.5/p.w)+0.5;
    return all(greaterThanEqual(previous,vec3(0.0))) && all(lessThan(previous,vec3(1.0)));
}
