#version 330
#moj_import <gdynworld:celestial/sky.glsl>
#moj_import <gdynworld:celestial/shadow.glsl>
#moj_import <gdynworld:celestial/cloud.glsl>
#moj_import <gdynworld:terrain_fluid.glsl>
uniform sampler2D Sampler0;
uniform sampler2D OpaqueDepthSampler;
uniform mat4 ProjMat;
uniform vec4 ColorModulator;
uniform vec3 CameraPos;
uniform vec3 CameraLocal;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float ThickFog;
uniform float UnderWater;
uniform float Least;
uniform vec4 WaterIds;      // 开阔的水、含水方块里的水；波纹强弱
uniform float ViewPass;
in vec4 tint;
in vec2 texCoord0;
in vec2 light;
in vec3 rel;
flat in uint material;
layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 surface;     // 水面法线、离镜头多远（屏幕反射用）

float along(float depth) { return ProjMat[3][2] / (depth * 2.0 - 1.0 + ProjMat[2][2]); }

float height(vec2 p) {
    float h = 0.0, a = 1.0;
    vec2 d = vec2(0.8, 0.6);
    for (int i = 0; i < 4; i++) {
        h += a * sin(dot(p, d) + Clock * (1.1 + 0.35 * float(i)) + a * 2.0 * sin(dot(p, d.yx * vec2(-0.7, 0.7))));
        p *= 1.83;
        d = vec2(d.x * 0.36 - d.y * 0.93, d.x * 0.93 + d.y * 0.36);
        a *= 0.55;
    }
    return h;
}

void main() {
    vec3 dir = normalize(rel), face = terrain_face_normal(rel);
    bool water = material > 0u && (material == uint(WaterIds.x) || material == uint(WaterIds.y));
    vec4 tex = texture(Sampler0, texCoord0) * tint * ColorModulator;
    if (tex.a < 0.004) discard;
    if (ViewPass > 0.5) { fragColor = tex; return; }
    vec3 lit;
    float alpha = tex.a, shade = LightDir.w > 0.0 ? cel_shadow(rel, face, light.y, gl_FragCoord.xy) : 0.0, dist = length(rel);
    if (shade > 0.0) shade *= cel_cloud_shade(rel, CameraPos.y);
    surface = vec4(0.0);
    if (water) {
        vec3 n = face;
        float flat_ = terrain_fluid_horizontal(face), calm = 1.0 - smoothstep(35.0, 130.0, dist);
        vec2 p = (rel + CameraLocal).xz * 1.15;
        if (flat_ > 0.5 && calm > 0.0) {
            float h = height(p), e = 0.08;
            vec2 slope = vec2(height(p + vec2(e, 0)) - h, height(p + vec2(0, e)) - h) / e * 0.018 * WaterIds.z * calm;
            n = normalize(vec3(-slope.x, 1.0, -slope.y) * vec3(1.0, sign(face.y), 1.0));
        }
        float view = max(dot(n, -dir), 0.02), fresnel = 0.04 + 0.96 * pow(1.0 - view, 5.0);
        float behind = texelFetch(OpaqueDepthSampler, ivec2(gl_FragCoord.xy), 0).r;
        float deep = max(along(behind) - along(gl_FragCoord.z), 0.0) * dist / max(along(gl_FragCoord.z), 0.05);
        if (behind >= 1.0) deep = 40.0;
        if (UnderWater > 0.5) deep = 0.0;
        // Beer-Lambert 物理水深吸收：浅水清澈偏青绿，深水沉稳深邃（告别高饱和亮蓝塑料感）
        vec3 transmit = exp(-deep * vec3(0.42, 0.14, 0.08));
        vec3 body = mix(vec3(0.015, 0.055, 0.075), cel_albedo(tint.rgb) * vec3(0.08, 0.24, 0.28), transmit);
        body = mix(vec3(cel_luma(body)), body, 0.65);
        lit = cel_light(body, vec3(0, 1, 0), light.x, light.y, shade * 0.55 + 0.18 * light.y, 1.0, 0.0, SunWay.y, Least, -dir);
        vec3 mirror = reflect(dir, n);
        mirror.y = abs(mirror.y);
        vec3 sky = SkyInfo.w > 1.5 ? cel_end_sky(mirror) : SkyInfo.w > 0.5 ? cel_decode(FogColor.rgb) : cel_sky_base(mirror);
        if (Cloud.w > 0.5 && mirror.y > 0.08) {   // 倒影里的云：只看一眼
            float d = cel_cloud_density(vec3(rel.x + mirror.x / mirror.y * (Cloud.x - CameraPos.y), Cloud.x + Cloud.y * 0.25, rel.z + mirror.z / mirror.y * (Cloud.x - CameraPos.y)), false);
            sky = mix(sky, cel_direct(SunWay.y) * 0.62 + cel_ambient(SunWay.y) * 0.5, d * smoothstep(0.08, 0.3, mirror.y) * 0.9);
        }
        sky *= light.y * light.y;
        if (UnderWater > 0.5) {   // 从水里往上看：斜的地方全反射，正上方透出青绿天光窗
            fresnel = smoothstep(0.75, 0.55, view);
            sky = mix(cel_decode(FogColor.rgb), cel_ambient(SunWay.y) * vec3(0.09, 0.36, 0.42), 0.80);
        }
        float absorb = 1.0 - exp(-deep * 0.26);
        alpha = max(mix(0.08, 0.95, absorb), 0.0);
        alpha = alpha + (1.0 - alpha) * fresnel;
        lit = mix(lit, sky, clamp(fresnel / max(alpha, 1e-3), 0.0, 1.0));
        vec3 h = normalize(LightDir.xyz - dir);
        float s = pow(max(dot(n, h), 0.0), 520.0) * 10.0 * shade;
        lit += cel_direct(SunWay.y) * s;
        // 岸边一圈浅白
        float foam = smoothstep(0.20, 0.0, deep) * flat_ * (1.0 - UnderWater) * (behind < 1.0 ? 1.0 : 0.0);
        lit += cel_ambient(SunWay.y) * foam * 0.30 * light.y;
        alpha = clamp(alpha + s * 0.3 + foam * 0.15, 0.0, 1.0);
        surface = vec4(n, dist);
    } else {
        // 玻璃、冰：底色受光，太阳方向有一点高光
        lit = cel_light(cel_albedo(tex.rgb), face, light.x, light.y, shade, 1.0, 0.35, SunWay.y, Least, -dir);
        float s = pow(max(dot(face, normalize(LightDir.xyz - dir)), 0.0), 200.0) * shade;
        lit += cel_direct(SunWay.y) * s;
        alpha = clamp(alpha + s, 0.0, 1.0);
    }
    lit = cel_fog(lit, rel, ThickFog, FogColor, vec2(FogStart, FogEnd));
    fragColor = vec4(cel_encode(lit), alpha);
}
