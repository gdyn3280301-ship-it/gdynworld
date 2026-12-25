#version 150

// 热的方块：发光是加上去的，烧黑是盖上去的，一遍画完（混合 ONE, 1-SRC_ALPHA）。
// vertexColor.a = 温度 / 1400，vertexColor.r = 烧焦了几成，uv = 面上的位置（一格是 1）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;

out vec4 fragColor;

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float soft(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

vec3 ember(float t) {
    vec3 c = mix(vec3(0.32, 0.012, 0.0), vec3(1.0, 0.22, 0.02), smoothstep(480.0, 850.0, t));
    return mix(c, vec3(1.0, 0.78, 0.42), smoothstep(850.0, 1300.0, t));
}

void main() {
    // 和贴图一样大的像素格，热的深浅才长在方块上
    vec2 px = (floor(uv * 16.0) + 0.5) / 16.0;
    float grain = hash(px), cloud = soft(px * 3.0) * 0.65 + soft(px * 7.0 + 9.0) * 0.35;
    float charred = vertexColor.r, t = vertexColor.a * 1400.0;
    float hot = t * (0.86 + 0.2 * cloud + 0.05 * grain) * (1.0 + 0.012 * sin(Time * 5.0 + cloud * 20.0));
    float glow = smoothstep(430.0, 1050.0, hot);
    vec3 light = ember(hot) * (0.25 * smoothstep(430.0, 560.0, hot) + 0.95 * glow * glow);
    // 焦了的壳是黑的，热从裂缝里透出来
    float burnt = smoothstep(0.02, 0.5, charred), vein = 1.0 - smoothstep(0.02, 0.13, abs(cloud - 0.5));
    light *= 1.0 - 0.9 * burnt;
    light += burnt * vein * smoothstep(280.0, 480.0, t) * vec3(1.0, 0.27, 0.04) * (0.55 + 0.3 * sin(Time * 2.3 + cloud * 31.0));
    float soot = clamp(charred * (0.75 + 0.45 * grain), 0.0, 0.88) * (1.0 - 0.5 * burnt * vein * smoothstep(280.0, 480.0, t));
    if (max(light.r, soot) < 0.01) discard;
    fragColor = vec4(light + vec3(0.03, 0.025, 0.02) * soot, soot);
}
