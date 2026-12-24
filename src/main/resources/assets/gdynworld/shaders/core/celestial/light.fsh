#version 330
// 不透明的东西都画完、水和玻璃还没画：统一算光照，天空也在这里画
#moj_import <gdynworld:celestial/sky.glsl>
#moj_import <gdynworld:celestial/shadow.glsl>
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D NormalSampler;
uniform sampler2D LightSampler;
uniform sampler2D ObjectSampler;
uniform sampler2D ObjectAlbedoSampler;
uniform sampler2D AoSampler;
uniform sampler2D GiSampler;
uniform samplerBuffer LightBuffer;
uniform int LightCount;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform vec2 TargetSize;
uniform vec3 CameraPos;
uniform vec3 CameraLocal;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float ThickFog;
uniform float UnderWater;
uniform float Least;        // 最低亮度（亮度滑块、夜视）
uniform vec4 Traced;        // 开没开光线追踪、追踪多远、远处的灯从哪开始没进表
uniform vec4 Effect;        // 云的层数、墙角变暗、湿地面
in float strength;
out vec4 fragColor;

float occlusion(vec2 uv, float depth) {
    if (Effect.y <= 0.0) return 1.0;
    // 半分辨率的图按深度挑邻居放大，物体边上不漏白
    vec2 size = vec2(textureSize(AoSampler, 0)), base = uv * size - 0.5, f = fract(base);
    ivec2 at = ivec2(floor(base)), most = ivec2(size) - 1;
    float sum = 0.0, all = 0.0, mine = 1.0 / max(1.0 - depth, 1e-8);
    for (int y = -1; y <= 2; y++) for (int x = -1; x <= 2; x++) {
        ivec2 c = clamp(at + ivec2(x, y), ivec2(0), most);
        float d = 1.0 / max(1.0 - textureLod(DepthSampler, (vec2(c) + 0.5) / size, 0.0).r, 1e-8);
        float w = 1.0 / (0.02 + abs(d - mine) / mine);
        sum += texelFetch(AoSampler, c, 0).r * w;
        all += w;
    }
    return sum / all;
}

// 光线追踪的图放大回来：只取同一个面上的邻居
vec4 traced(vec2 uv, float dist, vec3 n, bool still) {
    if (Traced.x <= 0.0 || dist > Traced.y) return vec4(0.0);
    vec2 size = vec2(textureSize(GiSampler, 0)), base = uv * size - 0.5, f = fract(base);
    ivec2 at = ivec2(floor(base)), most = ivec2(size) - 1;
    vec4 sum = vec4(0.0);
    for (int y = 0; y <= 1; y++) for (int x = 0; x <= 1; x++) {
        ivec2 c = clamp(at + ivec2(x, y), ivec2(0), most);
        vec4 g = texelFetch(GiSampler, c, 0);
        if (g.w == 0.0) continue;
        float w = ((x == 1 ? f.x : 1.0 - f.x) * (y == 1 ? f.y : 1.0 - f.y) + 0.02) / (0.02 + abs(abs(g.w) - dist) / dist);
        vec2 full = vec2(textureSize(DepthSampler, 0));
        if (still) w *= pow(max(dot(textureLod(NormalSampler, (floor((vec2(c) + 0.5) / size * full - 0.25) + 0.5) / full, 0.0).xyz, n), 0.0), 4.0) + 1e-4;   // 墙和地交界两边一样远，要看朝向
        sum += vec4(g.rgb, 1.0) * w;
    }
    return sum.w > 1e-5 ? vec4(sum.rgb / sum.w, smoothstep(Traced.y, Traced.y * 0.8, dist) * Traced.x) : vec4(0.0);
}

// 光线追踪没管到的地方，会动的灯：没有影子。摆着的灯原版的方块光已经算过，跳过
vec3 lamps(vec3 rel, vec3 n) {
    vec3 sum = vec3(0.0);
    for (int i = 0; i < LightCount; i++) {
        vec4 l = texelFetch(LightBuffer, i * 4);
        vec3 to = l.xyz - rel;
        float d2 = dot(to, to), k = d2 / (l.w * l.w);
        if (k >= 1.0 || texelFetch(LightBuffer, i * 4 + 3).x > 0.0) continue;
        k = 1.0 - k * k;
        sum += texelFetch(LightBuffer, i * 4 + 2).rgb * k * k * 3.0 / (1.0 + 0.28 * d2) * (0.25 + 0.75 * max(dot(n, to) / sqrt(max(d2, 1e-4)), 0.0));
    }
    return sum;
}

float caustics(vec2 p) {
    float v = 0.0;
    for (int i = 0; i < 3; i++) {
        p += vec2(sin(p.y * 1.3 + Clock * 1.1), cos(p.x * 1.1 - Clock * 0.9)) * 0.55;
        v += abs(sin(p.x + p.y * 0.6)) * abs(cos(p.y - p.x * 0.4));
        p *= 1.35;
    }
    return pow(1.0 - v / 3.0, 5.0) * 2.6;
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec3 scene = textureLod(SceneSampler, uv, 0.0).rgb;
    float depth = textureLod(DepthSampler, uv, 0.0).r;
    vec4 v = InvProjMat * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    vec3 rel = mat3(InvViewMat) * (v.xyz / v.w);
    float dist = length(rel);
    vec3 dir = rel / max(dist, 1e-4);
    vec3 lit;
    if (depth >= 1.0) {
        lit = SkyInfo.w > 1.5 ? cel_end_sky(dir) : SkyInfo.w > 0.5 ? cel_decode(scene) : cel_sky(dir, CameraPos, int(Effect.x));
        if (ThickFog > 0.5) lit = cel_decode(FogColor.rgb);
        fragColor = vec4(cel_dither(cel_encode(lit), gl_FragCoord.xy), 1.0);
        return;
    }
    vec4 surface = textureLod(NormalSampler, uv, 0.0), info = textureLod(LightSampler, uv, 0.0), body = textureLod(ObjectAlbedoSampler, uv, 0.0);
    bool object = body.a > 0.5, terrain = !object && info.a > 0.5 && abs(surface.w - dist) < 0.03 + dist * 0.012;
    if (object || terrain) {
        vec3 n, albedo, extra = vec3(0.0);
        float block, sky, plant = 0.0, glow = 0.0;
        if (object) {
            vec4 o = textureLod(ObjectSampler, uv, 0.0);
            n = cel_unpack_normal(o.xy);
            if (dot(n, dir) > 0.0) n = -n;     // 双面的薄片
            block = o.z;
            sky = o.w;
            albedo = cel_albedo(body.rgb);
            // 画出来比底色还亮的部分是它自己发的光
            extra = max(cel_decode(scene) - albedo * 2.6 - 0.05, 0.0);
        } else {
            n = surface.xyz;
            block = info.x;
            sky = info.y;
            plant = abs(info.z - 0.5) < 0.1 ? 1.0 : 0.0;
            glow = info.z > 0.9 ? 1.0 : 0.0;
            albedo = cel_albedo(scene);
            if (Effect.z > 0.0) {
                float wet = SkyInfo.x * smoothstep(0.90, 0.97, sky) * smoothstep(0.5, 0.9, n.y) * Effect.z;
                albedo *= 1.0 - 0.38 * wet;
            }
        }
        float shade = LightDir.w > 0.0 ? cel_shadow(rel, n, sky, gl_FragCoord.xy) : 0.0;
        float ao = mix(1.0, occlusion(uv, depth), Effect.y);
        if (UnderWater > 0.5) {
            vec3 w = rel + CameraLocal;
            shade *= 0.45 + caustics(w.xz * 0.9 + LightDir.xz * w.y) * 0.9;
        }
        vec4 gi = terrain && info.a < 0.9 ? vec4(0.0) : traced(uv, dist, n, terrain);   // 船身不追踪
        gi.rgb += cel_block(block) * mix(0.07, 1.0, smoothstep(Traced.z - 8.0, Traced.z, dist));   // 绕过墙角的那点光
        lit = cel_light_traced(albedo, n, block, sky, shade, mix(ao, sqrt(ao), gi.w), plant, SunWay.y, Least, -dir, gi);
        if (gi.w < 1.0) lit += albedo * lamps(rel, n) * ao * (1.0 - gi.w);
        if (terrain && abs(info.z - 0.75) < 0.1) {   // 远景里的水：盖一层天空的倒影
            float view = max(dot(n, -dir), 0.02);
            lit = mix(lit * vec3(0.45, 0.65, 0.80), cel_sky_base(vec3(dir.x, abs(dir.y), dir.z)) * sky, 0.02 + 0.98 * pow(1.0 - view, 5.0));
        }
        lit += albedo * glow * smoothstep(0.12, 0.7, cel_luma(albedo)) * 1.9 + extra;
    } else lit = cel_decode(scene);   // 没认出来的照原版的样子
    lit = cel_fog(lit, rel, ThickFog, FogColor, vec2(FogStart, FogEnd));
    fragColor = vec4(cel_dither(cel_encode(lit), gl_FragCoord.xy), 1.0);
}
