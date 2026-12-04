#version 150

// 内置扭曲：热浪。背后的画面按时间上下抖动，越靠近中心越强，边缘淡出。
// Params.x = 强度（像素，默认 6），Params.y = 频率（默认 1）。地面或公告板都行。
in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float d = length(uv - 0.5) * 2.0;
    if (d > 1.0) {
        discard;
    }
    float strength = (Params.x > 0.0 ? Params.x : 6.0) * (1.0 - d) * (Progress > 0.0 ? 1.0 - Progress : 1.0);
    float freq = Params.y > 0.0 ? Params.y : 1.0;
    vec2 offset = vec2(sin(uv.y * 25.0 + Time * 7.0 * freq), cos(uv.x * 21.0 + Time * 5.0 * freq)) * strength / ScreenSize;
    vec2 screen = gl_FragCoord.xy / ScreenSize;
    vec3 c = texture(SceneSampler, screen + offset).rgb;
    fragColor = vec4(mix(c, c * vertexColor.rgb, 0.08 * (1.0 - d)), 1.0);
}
