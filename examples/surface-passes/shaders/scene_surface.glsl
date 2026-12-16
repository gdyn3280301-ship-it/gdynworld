// World coordinates relative to this camera. Safe for scaled targets and screen edges.
uniform sampler2D DepthSampler;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform vec2 TargetSize;

ivec2 scenePixel() {
    ivec2 size = textureSize(DepthSampler,0);
    return min(ivec2(gl_FragCoord.xy / TargetSize * vec2(size)), size-1);
}

float sceneZ(ivec2 p) {
    return texelFetch(DepthSampler,clamp(p,ivec2(0),textureSize(DepthSampler,0)-1),0).r;
}

vec3 sceneRelative(ivec2 p, float z) {
    vec2 uv = (vec2(p)+0.5)/vec2(textureSize(DepthSampler,0));
    vec4 v = InvProjMat * vec4(uv*2.0-1.0,z*2.0-1.0,1.0);
    return (InvViewMat * vec4(v.xyz/v.w,1.0)).xyz;
}

vec3 sceneTangent(ivec2 p, ivec2 axis, vec3 center) {
    ivec2 hi = textureSize(DepthSampler,0)-1;
    ivec2 a = min(p+axis,hi), b = max(p-axis,ivec2(0));
    vec3 forward = sceneRelative(a,sceneZ(a))-center;
    vec3 back = center-sceneRelative(b,sceneZ(b));
    if (all(equal(a,p))) return back;
    if (all(equal(b,p))) return forward;
    return dot(forward,forward)<dot(back,back) ? forward : back;
}

vec3 sceneNormal(ivec2 p, vec3 center) {
    vec3 n = cross(sceneTangent(p,ivec2(1,0),center),sceneTangent(p,ivec2(0,1),center));
    return n * inversesqrt(max(dot(n,n),1e-24));
}
