#version 330
// 光线追踪（半分辨率）：每个像素每帧打一条反弹光线、一条照灯的影子光线，和前面几十帧攒在一起
#moj_import <gdynworld:celestial/voxel.glsl>
#moj_import <gdynworld:celestial/surface.glsl>
uniform sampler2D HistorySampler;
uniform float HistorySamplerValid;
uniform mat4 ClipToPrevious;
uniform vec4 TemporalInfo;
uniform vec2 TargetSize;
uniform samplerBuffer CelLamps;    // 每盏两个：位置（相对 LampBase）和照多远，颜色和自己多大
uniform sampler3D CelGrid;         // 世界每 8 格一格，叠着 4 层，每层 4 个编号（从 1 数，0 是没有了）
uniform vec3 LampBase;
uniform vec4 Effect;      // 开、最多几步、多远、第几帧
in float strength;
out vec4 fragColor;       // 受到的光；w 是离镜头多远，刚露出来的是负的

vec2 noise2(vec2 pixel, float frame) {
    vec2 p = pixel + 5.588238 * mod(frame, 64.0);
    return vec2(cel_noise(p), cel_noise(p.yx + vec2(47.0, 17.0)));
}

void main() {
    vec2 uv = cel_texel(gl_FragCoord.xy / TargetSize);
    fragColor = vec4(0.0);
    float depth = textureLod(DepthSampler, uv, 0.0).r;
    if (depth >= 1.0) return;
    vec3 rel = cel_position(uv, depth);
    float dist = length(rel);
    if (dist > Effect.z) return;
    vec2 level;
    vec4 n = cel_normal(uv, dist, rel / max(dist, 1e-4), level);
    if (n.w < 0.5) return;
    if (textureLod(ObjectAlbedoSampler, uv, 0.0).a <= 0.5 && textureLod(LightSampler, uv, 0.0).a < 0.9) return;   // 船身：三维图里没有船，追出来船舱里也见天
    vec2 u = noise2(gl_FragCoord.xy, Effect.w), w = noise2(gl_FragCoord.xy + 91.0, Effect.w * 1.7);
    vec3 from = rel + n.xyz * (0.02 + dist * 0.002);
    // 余弦分布的方向
    float a = u.x * 6.2831853, z = u.y * 2.0 - 1.0, s = sqrt(max(1.0 - z * z, 0.0));
    vec3 d = normalize(n.xyz * 1.001 + vec3(cos(a) * s, z, sin(a) * s));
    vec3 light = cel_seen(cel_march(from, d, 28.0, int(Effect.y), w.x), from, d);
    // 灯：按这里分到多少光随机挑一盏，只给它打影子
    float sum = 0.0, pick = w.y;
    vec4 bestAt = vec4(0.0), bestBody = vec4(-1.0);
    for (int i = 0; i < LightCount; i++) {
        vec4 l = texelFetch(LightBuffer, i * 4);
        vec3 to = l.xyz - from;
        float d2 = dot(to, to);
        if (d2 >= l.w * l.w) continue;
        float g = cel_reach(d2, l.w) * clamp(dot(n.xyz, to) / sqrt(max(d2, 1e-4)) + 0.05, 0.0, 1.0) * cel_luma(texelFetch(LightBuffer, i * 4 + 2).rgb);
        if (g <= 0.0) continue;
        sum += g;
        float p = g / sum;
        if (pick < p) { bestAt = l; bestBody = vec4(texelFetch(LightBuffer, i * 4 + 2).rgb, texelFetch(LightBuffer, i * 4 + 3).x); pick /= p; }
        else pick = (pick - p) / max(1.0 - p, 1e-5);
    }
    ivec3 slot = ivec3(floor((from + CameraLocal) / 8.0)) & 15;
    for (int k = 0; k < 16; k++) {
        int id = int(texelFetch(CelGrid, ivec3(slot.xy, slot.z * 4 + (k >> 2)), 0)[k & 3] * 255.0 + 0.5) - 1;
        if (id < 0) break;
        vec4 l = texelFetch(CelLamps, id * 2), c = texelFetch(CelLamps, id * 2 + 1);
        l.xyz += LampBase;
        vec3 to = l.xyz - from;
        float d2 = dot(to, to);
        if (d2 >= l.w * l.w) continue;
        float g = cel_reach(d2, l.w) * clamp(dot(n.xyz, to) / sqrt(max(d2, 1e-4)) + 0.05, 0.0, 1.0) * cel_luma(c.rgb);
        if (g <= 0.0) continue;
        sum += g;
        float p = g / sum;
        if (pick < p) { bestAt = l; bestBody = c; pick /= p; }
        else pick = (pick - p) / max(1.0 - p, 1e-5);
    }
    if (bestBody.w >= 0.0) {
        vec3 soft = vec3(cos(a) * s, z, sin(a) * s) * 0.18, to = bestAt.xyz + soft - from;
        float far = length(to), stop = far - bestBody.w;
        if (stop <= 0.0 || !cel_march(from, to / far, stop, int(Effect.y), w.x).hit) {
            light += bestBody.rgb / max(cel_luma(bestBody.rgb), 1e-3) * sum;
        }
    }
    light = min(light, vec3(5.0));
    // 接上一帧：四个邻居里挑深度对得上的
    vec3 old = vec3(0.0);
    float trust = 0.0, fresh = 0.0;
    vec4 q = ClipToPrevious * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    if (HistorySamplerValid > 0.5 && Effect.x > 0.5 && TemporalInfo.x > 0.5 && q.w > 0.0) {
        vec2 at = q.xy / q.w * 0.5 + 0.5, p = at * TargetSize - 0.5, f = fract(p);
        ivec2 base = ivec2(floor(p));
        if (all(greaterThan(at, vec2(0.0))) && all(lessThan(at, vec2(1.0)))) for (int i = 0; i < 4; i++) {
            ivec2 o = ivec2(i & 1, i >> 1);
            vec4 h = texelFetch(HistorySampler, clamp(base + o, ivec2(0), ivec2(TargetSize) - 1), 0);
            if (h.w == 0.0 || abs(abs(h.w) - dist) > 0.25 + dist * 0.06) continue;
            float k = (o.x == 1 ? f.x : 1.0 - f.x) * (o.y == 1 ? f.y : 1.0 - f.y) + 1e-4;
            old += h.rgb * k;
            trust += k;
            if (h.w < 0.0) fresh += k;
        }
    }
    float side = -1.0;
    if (trust > 0.01) {
        bool young = fresh / trust > 0.5;
        light = mix(old / trust, light, young ? 0.25 : 0.055);
        if (!young || w.x < 0.12) side = 1.0;
    }
    fragColor = vec4(light, dist * side);
}
