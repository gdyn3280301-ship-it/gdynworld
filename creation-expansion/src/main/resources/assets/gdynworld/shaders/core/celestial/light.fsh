#version 330
// 不透明的东西都画完、水和玻璃还没画：统一算光照，天空也在这里画
#moj_import <gdynworld:celestial/sky.glsl>
#moj_import <gdynworld:celestial/shadow.glsl>
#moj_import <gdynworld:celestial/cloud.glsl>
uniform sampler2D CloudSampler;
uniform sampler2D GlassSampler;
uniform sampler2D MaterialSampler;
uniform vec4 Extra;         // 有没有染色玻璃的图、有没有材质图、镜面反光要不要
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
    return sum.w > 1e-5 ? vec4(sum.rgb / sum.w, smoothstep(Traced.y, Traced.y * 0.55, dist) * Traced.x) : vec4(0.0);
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

// 半分辨率的云放大时把颗粒抹匀
vec4 clouds(vec2 uv) {
    vec2 e = 0.8 / vec2(textureSize(CloudSampler, 0));
    return (textureLod(CloudSampler, uv + e, 0.0) + textureLod(CloudSampler, uv - e, 0.0) + textureLod(CloudSampler, uv + vec2(e.x, -e.y), 0.0) + textureLod(CloudSampler, uv + vec2(-e.x, e.y), 0.0)) * 0.25;
}

// 粗糙面的太阳高光（GGX）
float gleam(vec3 n, vec3 eye, float rough) {
    vec3 h = normalize(LightDir.xyz + eye);
    float a = max(rough * rough, 0.004), nh = max(dot(n, h), 0.0), nl = max(dot(n, LightDir.xyz), 0.0), nv = max(dot(n, eye), 0.05), a2 = a * a, d = nh * nh * (a2 - 1.0) + 1.0;
    return min(a2 / (3.14159 * d * d) * 0.25 / mix(nl + nv, 2.0 * nl * nv + 0.05, 0.5) * nl, 30.0);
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
        if (Cloud.w > 0.5) {
            vec4 cloud = clouds(uv);
            lit = lit * (1.0 - cloud.a) + cloud.rgb;
        }
        if (ThickFog > 0.5) lit = cel_decode(FogColor.rgb);
        fragColor = vec4(cel_dither(cel_encode(lit), gl_FragCoord.xy), 1.0);
        return;
    }
    vec4 surface = textureLod(NormalSampler, uv, 0.0), info = textureLod(LightSampler, uv, 0.0), body = textureLod(ObjectAlbedoSampler, uv, 0.0);
    bool object = body.a > 0.5, terrain = !object && info.a > 0.5 && abs(surface.w - dist) < 0.03 + dist * 0.012;
    if (object || terrain) {
        vec3 n, albedo, extra = vec3(0.0);
        float block, sky, plant = 0.0, glow = 0.0, smooth_ = 0.0, hollow = 1.0;
        vec3 f0 = vec3(0.02);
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
                // 积水的地方是平的，反光；没积水的只是湿
                if (wet > 0.01) smooth_ = wet * mix(0.45, 0.95, smoothstep(0.50, 0.62, cel_fbm((rel + CameraPos).xz * 0.35, 3)));
                if (smooth_ > 0.7) n = normalize(mix(n, vec3(0, 1, 0), 0.9));
            }
            if (Extra.y > 0.5) {
                vec4 m = textureLod(MaterialSampler, uv, 0.0);
                float metal = step(229.5 / 255.0, m.g);
                smooth_ = max(smooth_, m.r);
                f0 = max(f0, mix(vec3(m.g), albedo, metal));
                extra += albedo * m.b * 3.2;
                hollow = m.a;
                albedo *= 1.0 - 0.85 * metal;
            }
        }
        float shade = LightDir.w > 0.0 ? cel_shadow(rel, n, sky, gl_FragCoord.xy) : 0.0;
        if (shade > 0.0) shade *= cel_cloud_shade(rel, CameraPos.y);
        if (Extra.x > 0.5) cel_tint = textureLod(GlassSampler, uv, 0.0).rgb;
        float ao = mix(1.0, occlusion(uv, depth), Effect.y) * hollow;
        if (UnderWater > 0.5) {
            vec3 w = rel + CameraLocal;
            shade *= 0.42 + caustics(w.xz * 0.85 + LightDir.xz * w.y) * 1.25;
        }
        vec4 gi = terrain && info.a < 0.9 ? vec4(0.0) : traced(uv, dist, n, terrain);   // 船身不追踪
        gi.rgb += cel_block(block) * mix(1.0, mix(0.07, 1.0, smoothstep(Traced.z - 8.0, Traced.z, dist)), gi.w);   // 绕过墙角的那点光
        lit = cel_light_traced(albedo, n, block, sky, shade, mix(ao, sqrt(ao), gi.w), plant, SunWay.y, Least, -dir, gi);
        if (gi.w < 1.0) lit += albedo * lamps(rel, n) * ao * (1.0 - gi.w);
        if (Traced.x > 0.0 && gi.w < 1.0 && SkyInfo.w < 0.5) {   // 追踪的那一圈用的是真天空的颜色，圈外也按它算，不然傍晚脚边一圈暗
            vec3 dome = vec3(0.0);
            for (int i = 0; i < 4; i++) dome += cel_sky_base(vec3(i < 2 ? float(i * 2 - 1) : 0.0, 0.85, i < 2 ? 0.0 : float(i * 2 - 5)) * 0.762) * 0.25;
            lit += albedo * (dome - cel_ambient(SunWay.y)) * 0.5 * sky * sky * (0.62 + 0.38 * n.y) * ao * (1.0 - gi.w) * Traced.x;
        }
        if (terrain && abs(info.z - 0.75) < 0.1) {   // 远景里的水：与近景 Beer-Lambert 深水颜色对齐，消除远近突变
            float view = max(dot(n, -dir), 0.02);
            lit = mix(lit * vec3(0.08, 0.24, 0.28), cel_sky_base(vec3(dir.x, abs(dir.y), dir.z)) * sky * sky, 0.04 + 0.96 * pow(1.0 - view, 5.0));
        }
        if (smooth_ > 0.05) {
            float rough = 1.0 - smooth_, view = max(dot(n, -dir), 0.03);
            vec3 f = f0 + (max(vec3(smooth_), f0) - f0) * pow(1.0 - view, 5.0), way = reflect(dir, n);
            way.y = abs(way.y);
            vec3 seen = SkyInfo.w > 0.5 ? vec3(Least) : mix(cel_sky_base(way), cel_ambient(SunWay.y), rough) * sky * sky;
            seen = mix(seen, gi.rgb * 0.6, gi.w * (1.0 - sky));
            lit += (seen * ao * (1.0 - rough * rough) + cel_direct(SunWay.y) * cel_tint * shade * gleam(n, -dir, rough)) * f;
        }
        lit += albedo * glow * smoothstep(0.12, 0.7, cel_luma(albedo)) * 1.9 + extra;
    } else lit = cel_decode(scene);   // 没认出来的照原版的样子
    if (UnderWater > 0.5) {
        // 水下青绿色物理吸收雾，替代原版生硬纯蓝
        vec3 uwAbsorb = exp(-dist * vec3(0.11, 0.042, 0.032));
        vec3 uwFog = cel_ambient(SunWay.y) * vec3(0.05, 0.26, 0.32) + cel_direct(SunWay.y) * vec3(0.04, 0.14, 0.17) * LightDir.w;
        lit = mix(uwFog, lit * uwAbsorb, clamp(exp(-dist * 0.035), 0.0, 1.0));
    } else lit = cel_fog(lit, rel, ThickFog, FogColor, vec2(FogStart, FogEnd));
    if (Cloud.w > 0.5 && dist > abs(Cloud.x + (CameraPos.y > Cloud.x ? Cloud.y : 0.0) - CameraPos.y)) {   // 山和船在云的那一边
        vec4 cloud = clouds(uv);
        lit = lit * (1.0 - cloud.a) + cloud.rgb;
    }
    fragColor = vec4(cel_dither(cel_encode(lit), gl_FragCoord.xy), 1.0);
}
