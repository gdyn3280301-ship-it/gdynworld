#version 150

// 内置：屏幕边缘泛色（受击、狂暴这类）。Params.x = 强度（默认 0.6）。时长内先亮后淡。
in vec2 uv;
in vec4 vertexColor;

uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float d = length((uv - 0.5) * vec2(1.6, 1.0));
    float strength = Params.x > 0.0 ? Params.x : 0.6;
    float fade = Progress > 0.0 ? 1.0 - Progress : 1.0;
    float a = smoothstep(0.35, 0.95, d) * strength * fade * vertexColor.a;
    if (a <= 0.004) {
        discard;
    }
    fragColor = vec4(vertexColor.rgb, a);
}
