#version 150

// 极光的一道帘子。uv.x 沿着帘子（每道错开 1），uv.y 从下往上。Params.x 多亮。
uniform float Time;
uniform vec4 Params;
in vec2 uv;
in vec4 vertexColor;
out vec4 fragColor;

// 整数先取余：Time 很大时 sin 那种写法在相邻两格算出来对不上，帘子上会出竖缝
float hash(float p) {
    p = fract(mod(p, 1024.0) * 0.1031);
    p *= p + 33.33;
    return fract(p * (p + p));
}
float noise(float p) {
    float i = floor(p), f = fract(p);
    return mix(hash(i), hash(i + 1.0), f * f * (3.0 - 2.0 * f));
}

void main() {
    float t = Time, u = uv.x, h = uv.y, along = fract(u);
    float wave = noise(u * 5.0 + t * 0.035);
    // 竖着的光柱：粗细两层，慢慢横移
    float rays = 0.45 + 0.55 * noise(u * 46.0 + wave * 6.0 + t * 0.22);
    rays *= 0.6 + 0.4 * noise(u * 150.0 - t * 0.3 + wave * 9.0);
    float patches = smoothstep(0.22, 0.75, noise(u * 7.0 - t * 0.05) * 0.7 + noise(u * 2.6 + t * 0.03) * 0.5);
    float foot = 0.06 + 0.1 * wave;
    float tall = 0.35 + 0.65 * noise(u * 24.0 + t * 0.1);
    float up = (h - foot) / tall;
    float shape = smoothstep(-0.06, 0.05, up) * exp(-max(up, 0.0) * 3.6) * smoothstep(1.0, 0.8, h);
    float ends = smoothstep(0.0, 0.16, along) * smoothstep(1.0, 0.84, along);
    vec3 c = mix(vec3(0.16, 1.0, 0.52), vec3(0.14, 0.62, 0.95), smoothstep(0.1, 0.45, up));
    c = mix(c, vec3(0.62, 0.2, 0.85), smoothstep(0.35, 0.95, up));
    fragColor = vec4(c * shape * rays * patches * ends * vertexColor.a * Params.x, 0.0);
}
