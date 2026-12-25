#version 150

// 内置扭曲：热浪。背后的画面跟着往上滚的热气抖，越靠近中心越强，边缘淡出，热的地方红蓝稍微分开。
// 挡在热气前面的东西不会被拉歪。
// Params.x = 强度（像素，默认 6），Params.y = 频率（默认 1）。地面或公告板都行。
in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}

void main() {
    float d = length(uv - 0.5) * 2.0;
    if (d > 1.0) {
        discard;
    }
    float fade = (1.0 - d) * (Progress > 0.0 ? 1.0 - Progress : 1.0);
    float strength = (Params.x > 0.0 ? Params.x : 6.0) * fade * 2.0;
    float freq = Params.y > 0.0 ? Params.y : 1.0;
    vec2 p = uv * vec2(7.0, 5.0) * freq + vec2(0.0, Time * 2.2 * freq);
    vec2 offset = vec2(noise(p) + 0.5 * noise(p * 2.3) - 0.75, (noise(p + 17.0) - 0.5) * 0.6) * strength / ScreenSize;
    vec2 screen = gl_FragCoord.xy / ScreenSize;
    // 只有一层公告板的深度，采到比它近的就不偏
    if (texture(DepthSampler, screen + offset).r < gl_FragCoord.z) {
        offset = vec2(0.0);
    }
    vec3 c;
    c.r = texture(SceneSampler, screen + offset * 1.15).r;
    c.g = texture(SceneSampler, screen + offset).g;
    c.b = texture(SceneSampler, screen + offset * 0.85).b;
    fragColor = vec4(mix(c, c * vertexColor.rgb, 0.08 * (1.0 - d)), 1.0);
}
