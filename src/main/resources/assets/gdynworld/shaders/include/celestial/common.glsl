// 天穹光影各通道共用的约定。线性亮度 2.0 = 白天晒着太阳的白方块；中间图按 (亮度/2)^(1/2.2) 存（浮点图，亮过 2 的不丢），
// 所以原版着色器画的东西（粒子、玻璃、没认出来的物体）按原版颜色直接写进来，解出来正好是同一个亮度范围。
#ifndef CELESTIAL
#define CELESTIAL

vec3 cel_decode(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)) * 2.0; }
vec3 cel_encode(vec3 l) { return pow(max(l * 0.5, 0.0), vec3(1.0 / 2.2)); }
vec3 cel_albedo(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
float cel_luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

// 交错梯度噪声：每个像素不同、看不出规律
float cel_noise(vec2 pixel) { return fract(52.9829189 * fract(dot(floor(pixel), vec2(0.06711056, 0.00583715)))); }
vec3 cel_dither(vec3 c, vec2 pixel) { return c + (cel_noise(pixel) - 0.5) / 255.0; }

float cel_hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

vec2 cel_pack_normal(vec3 n) {
    n /= abs(n.x) + abs(n.y) + abs(n.z);
    vec2 s = vec2(n.x < 0.0 ? -1.0 : 1.0, n.y < 0.0 ? -1.0 : 1.0);
    vec2 e = n.z >= 0.0 ? n.xy : (1.0 - abs(n.yx)) * s;
    return e * 0.5 + 0.5;
}

vec3 cel_unpack_normal(vec2 e) {
    e = e * 2.0 - 1.0;
    vec3 n = vec3(e, 1.0 - abs(e.x) - abs(e.y));
    float t = max(-n.z, 0.0);
    n.x += n.x >= 0.0 ? -t : t;
    n.y += n.y >= 0.0 ? -t : t;
    return normalize(n);
}

// LightDir：现在照明的是太阳还是月亮，w 是强度（刚升起、快落下时为 0）；SkyInfo：雨、雷、月相亮度、天空种类（0 主世界 1 没有天空 2 末地）
uniform vec4 LightDir;
uniform vec4 SkyInfo;

float cel_day(float sunHeight) { return smoothstep(-0.14, 0.22, sunHeight); }
float cel_dusk(float sunHeight) { return exp(-pow((sunHeight - 0.04) * 5.5, 2.0)); }

vec3 cel_direct(float sunHeight) {
    float cloudy = 1.0 - SkyInfo.x * 0.88;
    if (sunHeight > 0.0) return mix(vec3(1.62, 1.46, 1.22), vec3(1.75, 0.78, 0.30), smoothstep(0.42, 0.04, sunHeight)) * LightDir.w * cloudy;
    return vec3(0.075, 0.105, 0.175) * LightDir.w * SkyInfo.z * cloudy;
}

vec3 cel_ambient(float sunHeight) {
    vec3 sky = mix(vec3(0.016, 0.024, 0.046), vec3(0.42, 0.55, 0.78), cel_day(sunHeight));
    sky = mix(sky, vec3(0.34, 0.29, 0.38), cel_dusk(sunHeight) * 0.6);
    vec3 grey = vec3(cel_luma(sky));
    return mix(sky, grey * 0.8, SkyInfo.x * 0.7) * (1.0 - SkyInfo.y * 0.35);
}

vec3 cel_block(float level) {
    float l = level * level * (0.35 + 0.65 * level * level);
    return mix(vec3(1.25, 0.52, 0.17), vec3(1.55, 1.08, 0.66), l) * l * 1.35;
}

vec3 cel_tint = vec3(1.0);     // 太阳光穿过染色玻璃剩下的颜色

// 一个不透明点的受光：albedo 线性底色；sky、block 是 0～1 的光照等级；shade 是太阳的可见度；plant 是透光的叶子
// traced 是光线追踪算出来的环境光和灯光，w 是用它几成
vec3 cel_light_traced(vec3 albedo, vec3 n, float block, float sky, float shade, float ao, float plant, float sunHeight, float least, vec3 toEye, vec4 traced) {
    float ndl = dot(n, LightDir.xyz);
    float lit = mix(clamp(ndl, 0.0, 1.0), 0.45 + 0.2 * clamp(ndl, 0.0, 1.0), plant);
    float through = plant * pow(clamp(dot(-toEye, LightDir.xyz), 0.0, 1.0), 5.0) * 0.8;
    vec3 direct = cel_direct(sunHeight) * (lit + through) * shade * cel_tint;
    // 天光：朝上最亮，朝下靠地面反上来的一点
    float open = sky * sky * (0.25 + 0.75 * sky);
    vec3 ambient = cel_ambient(sunHeight) * open * (0.62 + 0.38 * n.y);
    ambient += cel_direct(sunHeight) * open * 0.10 * (0.6 - 0.4 * n.y);
    vec3 base = vec3(least) * (0.8 + 0.2 * n.y);
    return albedo * (direct + (mix(ambient + cel_block(block), traced.rgb, traced.w) + base) * ao);
}

vec3 cel_light(vec3 albedo, vec3 n, float block, float sky, float shade, float ao, float plant, float sunHeight, float least, vec3 toEye) {
    return cel_light_traced(albedo, n, block, sky, shade, ao, plant, sunHeight, least, toEye, vec4(0.0));
}

#endif
