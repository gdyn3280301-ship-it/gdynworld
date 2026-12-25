#version 330
// 染色玻璃投下来的颜色（半分辨率）：往太阳走一段，穿过哪几格玻璃就乘上哪几格的颜色。附近没有染色玻璃就不走
#moj_import <gdynworld:celestial/voxel.glsl>
#moj_import <gdynworld:celestial/surface.glsl>
uniform vec2 TargetSize;
uniform vec4 Effect;      // 有没有玻璃、最远
in float strength;
out vec4 fragColor;

void main() {
    fragColor = vec4(1.0);
    if (Effect.x < 0.5 || LightDir.w <= 0.0) return;
    vec2 uv = cel_texel(gl_FragCoord.xy / TargetSize), level;
    float depth = textureLod(DepthSampler, uv, 0.0).r;
    if (depth >= 1.0) return;
    vec3 rel = cel_position(uv, depth);
    float dist = length(rel);
    if (dist > Effect.y) return;
    vec4 n = cel_normal(uv, dist, rel / max(dist, 1e-4), level);
    if (n.w < 0.5 || dot(n.xyz, LightDir.xyz) <= 0.0 || level.y < 0.05) return;
    float a = cel_noise(gl_FragCoord.xy + 5.588238 * Turn) * 6.2831853;
    vec3 d = normalize(LightDir.xyz + vec3(cos(a), 0.0, sin(a)) * 0.012), o = rel + n.xyz * 0.03;
    d = mix(d, vec3(1e-5), lessThan(abs(d), vec3(1e-5)));
    vec3 inv = 1.0 / abs(d), way = sign(d), end = max((VoxelMin - o) / d, (VoxelMax - o) / d);
    float far = min(end.x, min(end.y, end.z)) - 0.01;
    vec3 p = o + CameraLocal, cell = floor(p), side = (way * (cell - p) + way * 0.5 + 0.5) * inv, tint = vec3(1.0);
    ivec3 c = ivec3(cell), go = ivec3(way);
    float was = -1.0;
    for (int i = 0; i < 44; i++) {
        vec3 mask = step(side.xyz, side.yzx) * step(side.xyz, side.zxy);
        if (dot(side, mask) > far * dot(mask, vec3(1.0))) break;
        side += mask * inv;
        c += ivec3(mask) * go;
        vec4 v = texelFetch(CelVoxel, c & 127, 0);
        float solid = floor(v.a * 255.0 / 16.0);
        if (solid > 14.0) break;
        if (solid == 3.0) {
            if (was != dot(v.rgb, vec3(1.0, 7.0, 49.0))) tint *= mix(vec3(1.0), cel_albedo(v.rgb) * 1.6, 0.9);     // 同一种连着的几格只算一层
            was = dot(v.rgb, vec3(1.0, 7.0, 49.0));
        } else was = -1.0;
    }
    fragColor = vec4(min(tint, 1.2), 1.0);
}
