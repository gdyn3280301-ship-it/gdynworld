#version 150

// 内置屏幕扭曲：整个画面从中心荡开一圈水波（受击、法术命中、传送这类）。用 Shaders.screen()。
// Params.x = 强度（像素，默认 14），Params.y = 波纹密度（默认 30）。
in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    vec2 screen = gl_FragCoord.xy / ScreenSize;
    vec2 dir = screen - 0.5;
    float d = length(dir * vec2(ScreenSize.x / ScreenSize.y, 1.0));
    float strength = (Params.x > 0.0 ? Params.x : 14.0) * (1.0 - Progress);
    float density = Params.y > 0.0 ? Params.y : 30.0;
    float wave = sin(d * density - Progress * 20.0) * smoothstep(Progress + 0.25, Progress, d);
    vec2 offset = normalize(dir + 1e-5) * wave * strength / ScreenSize;
    vec3 c = texture(SceneSampler, screen + offset).rgb;
    fragColor = vec4(c, 1.0);
}
