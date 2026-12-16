// Read-only main-view depth. Positions returned by streamSurface are local to the stream.
uniform sampler2D StreamDepth;
uniform mat4 InverseVP;
uniform bool HasDepth;

vec3 streamUnproject(vec2 uv, float z) {
    vec4 p = InverseVP * vec4(vec3(uv,z)*2.0-1.0,1.0);
    return p.xyz/p.w;
}

#ifdef STREAM_UPDATE
uniform mat4 ViewProjection;
uniform vec3 Origin;

bool streamTangent(ivec2 pixel, ivec2 axis, vec2 stepUV, vec3 surface, out vec3 tangent) {
    float z0 = texelFetch(StreamDepth,pixel-axis,0).r;
    float z1 = texelFetch(StreamDepth,pixel+axis,0).r;
    if (z0 >= 1.0 && z1 >= 1.0) return false;
    vec2 uv = (vec2(pixel)+.5)*stepUV;
    vec2 delta = vec2(axis)*stepUV;
    vec3 a = surface-streamUnproject(uv-delta,z0);
    vec3 b = streamUnproject(uv+delta,z1)-surface;
    tangent = z0 >= 1.0 || (z1 < 1.0 && dot(b,b)<dot(a,a)) ? b : a;
    // Reject isolated pixels and large depth jumps across silhouettes.
    float z = texelFetch(StreamDepth,pixel,0).r;
    float footprint = length(streamUnproject(uv+delta,z)-surface);
    return length(tangent) <= 4.0*footprint;
}

bool streamSurface(vec3 position, float reach, out vec3 hit, out vec3 normal) {
    if (!HasDepth) return false;
    vec4 clip = ViewProjection * vec4(Origin+position,1.0);
    if (clip.w <= 0.0 || abs(clip.z) >= clip.w) return false;
    vec2 uv = clip.xy/clip.w*.5+.5;
    ivec2 size = textureSize(StreamDepth,0);
    vec2 pixel = uv*vec2(size);
    if (any(lessThan(pixel,vec2(1))) || any(greaterThanEqual(pixel,vec2(size)-1.0))) return false;
    ivec2 xy = ivec2(pixel);
    float z = texelFetch(StreamDepth,xy,0).r;
    if (z >= 1.0 || z > clip.z/clip.w*.5+.5) return false;
    vec2 stepUV = 1.0/vec2(size);
    vec3 surface = streamUnproject((vec2(xy)+.5)*stepUV,z);
    hit = surface-Origin;
    if (length(hit-position)>reach) return false;
    vec3 dx,dy;
    if (!streamTangent(xy,ivec2(1,0),stepUV,surface,dx) ||
        !streamTangent(xy,ivec2(0,1),stepUV,surface,dy)) return false;
    vec3 n = cross(dx,dy);
    if (dot(n,n)<1e-24) return false;
    normal = normalize(n);
    if (dot(normal,streamUnproject(uv,0.0)-surface)<0.0) normal = -normal;
    return true;
}
#else
// Signed distance along this pixel's ray, in blocks. Sky or no readable depth means no fade.
float streamGap() {
    if (!HasDepth) return 1e10;
    float z = texelFetch(StreamDepth,ivec2(gl_FragCoord.xy),0).r;
    if (z>=1.0) return 1e10;
    vec2 uv = gl_FragCoord.xy / vec2(textureSize(StreamDepth,0));
    return sign(z-gl_FragCoord.z) * distance(streamUnproject(uv,z),streamUnproject(uv,gl_FragCoord.z));
}
#endif
