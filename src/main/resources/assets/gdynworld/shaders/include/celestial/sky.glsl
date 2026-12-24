// 天空：瑞利 / 米氏散射的近似渐变、日月、星星、一层平面云。天空底色同时是雾的颜色，所以远处和天边接得上。
#ifndef CELESTIAL_SKY
#define CELESTIAL_SKY
#moj_import <gdynworld:celestial/common.glsl>

uniform vec3 SunWay;
uniform float Clock;

float cel_value(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(cel_hash(i), cel_hash(i + vec2(1, 0)), f.x), mix(cel_hash(i + vec2(0, 1)), cel_hash(i + vec2(1, 1)), f.x), f.y);
}

float cel_fbm(vec2 p, int octaves) {
    float v = 0.0, a = 0.5, sum = 0.0;
    for (int i = 0; i < octaves; i++) {
        v += a * cel_value(p);
        sum += a;
        p = mat2(0.8, -0.6, 0.6, 0.8) * p * 2.03 + 17.3;
        a *= 0.5;
    }
    return v / sum;
}

// 没有日月和云的天空；也用作远处的雾
vec3 cel_sky_base(vec3 dir) {
    float up = clamp(dir.y, 0.0, 1.0), low = pow(1.0 - up, 4.0), day = cel_day(SunWay.y), dusk = cel_dusk(SunWay.y);
    vec3 zenith = mix(vec3(0.0035, 0.006, 0.017), vec3(0.085, 0.235, 0.66), day);
    vec3 horizon = mix(vec3(0.016, 0.026, 0.055), vec3(0.50, 0.74, 1.12), day);
    zenith = mix(zenith, vec3(0.055, 0.075, 0.22), dusk * 0.7);
    float toward = 0.5 + 0.5 * dot(normalize(dir.xz + 1e-5), normalize(SunWay.xz + 1e-5));
    horizon = mix(horizon, mix(vec3(0.36, 0.25, 0.42), vec3(1.55, 0.62, 0.20), toward * toward), dusk * 0.85);
    vec3 sky = mix(zenith, horizon, low * 0.85 + 0.15 * (1.0 - up));
    float cosine = max(dot(dir, SunWay), 0.0);
    vec3 halo = mix(vec3(1.0, 0.85, 0.62), vec3(1.5, 0.55, 0.16), dusk);
    sky += halo * (pow(cosine, 9.0) * 0.20 + pow(cosine, 60.0) * 0.30) * day * smoothstep(-0.12, 0.05, SunWay.y);
    vec3 storm = mix(vec3(0.020, 0.024, 0.032), vec3(0.36, 0.41, 0.48), day) * (0.75 + 0.25 * low) * (1.0 - SkyInfo.y * 0.45);
    return mix(sky, storm, SkyInfo.x * 0.92);
}

vec3 cel_stars(vec3 dir) {
    // 按主方向的那个面打格子，不在天顶挤成一团
    vec3 a = abs(dir);
    vec2 uv = a.y > a.x && a.y > a.z ? dir.xz / a.y : a.x > a.z ? dir.yz / a.x + 7.0 : dir.xy / a.z + 13.0;
    vec2 cell = floor(uv * 90.0), f = fract(uv * 90.0) - 0.5;
    float r = cel_hash(cell);
    if (r < 0.955) return vec3(0.0);
    vec2 at = (vec2(cel_hash(cell + 3.1), cel_hash(cell + 7.7)) - 0.5) * 0.6;
    float size = 0.06 + 0.10 * cel_hash(cell + 11.3), twinkle = 0.75 + 0.25 * sin(Clock * (1.0 + r * 3.0) + r * 900.0);
    return mix(vec3(0.7, 0.82, 1.1), vec3(1.1, 0.92, 0.7), cel_hash(cell + 5.0)) * smoothstep(size, 0.0, length(f - at)) * twinkle * 0.9;
}

// rgb 云的颜色，a 遮住多少
vec4 cel_clouds(vec3 dir, vec3 eye, int octaves) {
    if (dir.y < 0.02) return vec4(0.0);
    vec2 p = (eye.xz + dir.xz / dir.y * max(200.0 - eye.y, 60.0)) * 0.0042 + vec2(Clock * 0.006, 0.0);
    float cover = mix(0.53, 0.30, SkyInfo.x);
    float d = smoothstep(cover, cover + 0.26, cel_fbm(p, octaves));
    if (d <= 0.0) return vec4(0.0);
    vec2 toSun = normalize(LightDir.xz + 1e-4) * 0.16;
    float inside = smoothstep(cover, cover + 0.34, cel_fbm(p + toSun, max(octaves - 1, 2)));
    float day = cel_day(SunWay.y), dusk = cel_dusk(SunWay.y), light = exp(-inside * 1.7) * (0.65 + 0.35 * d);
    float silver = pow(max(dot(dir, LightDir.xyz), 0.0), 8.0) * (1.0 - d * 0.7) * 0.8;
    vec3 bright = mix(vec3(0.045, 0.06, 0.10), vec3(1.75, 1.68, 1.58), day), dark = mix(vec3(0.010, 0.014, 0.028), vec3(0.50, 0.60, 0.78), day);
    bright = mix(bright, vec3(1.9, 0.85, 0.42), dusk * 0.8);
    dark = mix(dark, vec3(0.28, 0.20, 0.34), dusk * 0.7);
    vec3 c = mix(dark, bright, clamp(light + silver, 0.0, 1.3));
    c = mix(c, vec3(cel_luma(c)) * vec3(0.52, 0.56, 0.62), SkyInfo.x * 0.75) * (1.0 - SkyInfo.y * 0.4);
    return vec4(c, d * 0.94 * smoothstep(0.02, 0.16, dir.y));
}

vec3 cel_sky(vec3 dir, vec3 eye, int octaves) {
    vec3 sky = cel_sky_base(dir);
    float clear = 1.0 - SkyInfo.x * 0.95, above = smoothstep(-0.03, 0.02, dir.y);
    float night = 1.0 - cel_day(SunWay.y);
    if (night > 0.01) {
        float band = exp(-pow(dot(dir, normalize(vec3(0.5, 0.35, -0.79))) * 3.6, 2.0));
        sky += (cel_stars(dir) * smoothstep(0.0, 0.25, dir.y) + vec3(0.016, 0.018, 0.036) * band * cel_fbm(dir.xz * 5.0 + dir.y * 3.0, 3)) * night * clear;
    }
    float c = dot(dir, SunWay);
    sky += vec3(2.2, 1.9, 1.5) * smoothstep(0.99925, 0.99955, c) * clear * above * smoothstep(-0.08, 0.0, SunWay.y);
    // 月亮：盘面按月相亮度，半径略小
    float m = -c;
    float face = smoothstep(0.99935, 0.99960, m);
    sky += (vec3(0.80, 0.88, 1.05) * face * (0.72 + 0.28 * cel_value(dir.xz * 90.0 + dir.y * 60.0)) * (0.25 + 0.75 * SkyInfo.z) + vec3(0.05, 0.065, 0.10) * pow(max(m, 0.0), 90.0) * SkyInfo.z) * clear * above * smoothstep(0.1, -0.05, SunWay.y);
    if (octaves > 0) {
        vec4 cloud = cel_clouds(dir, eye, octaves);
        sky = mix(sky, cloud.rgb, cloud.a);
    }
    return sky;
}

vec3 cel_end_sky(vec3 dir) {
    float n = cel_fbm(dir.xz * 2.2 + dir.y * vec2(1.7, -1.3) + Clock * 0.002, 4), k = cel_fbm(dir.zy * 3.1 - n, 3);
    vec3 c = vec3(0.020, 0.010, 0.036) + vec3(0.15, 0.045, 0.26) * smoothstep(0.42, 0.85, n) + vec3(0.03, 0.09, 0.17) * smoothstep(0.55, 0.9, k);
    return c + cel_stars(dir) * 0.7;
}

// 雾：thick 是原版的浓雾（水里、岩浆里、下界、失明），照原版的颜色和范围；平常按视距走，外加一点大气
vec3 cel_fog(vec3 lit, vec3 rel, float thick, vec4 vanillaColor, vec2 range) {
    float far = max(length(rel.xz), abs(rel.y)), d = length(rel);
    if (thick > 0.5) {
        float f = range.y > range.x ? smoothstep(range.x, range.y, d) : 0.0;
        return mix(lit, cel_decode(vanillaColor.rgb), f * vanillaColor.a);
    }
    vec3 dir = rel / max(d, 1e-3);
    vec3 color = SkyInfo.w > 1.5 ? vec3(0.030, 0.016, 0.052) : cel_sky_base(vec3(dir.x, max(dir.y, 0.0), dir.z));
    float haze = 1.0 - exp(-pow(d / max(range.y, 1.0), 1.6) * mix(0.30, 2.0, SkyInfo.x));
    return mix(lit, color, max(haze, smoothstep(range.y * 0.78, range.y, far)));
}

#endif
