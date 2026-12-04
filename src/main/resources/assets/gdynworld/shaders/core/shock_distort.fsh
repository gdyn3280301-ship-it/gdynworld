#version 150

// 内置扭曲：冲击波折射。一圈向外扩散的环，环上把背后的画面往外推，像空气被压扁。
// Params.x = 强度（像素，默认 18），Params.y = 环粗细（0~1，默认 0.15）。
in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    vec2 dir = uv - 0.5;
    float d = length(dir) * 2.0;
    float width = Params.y > 0.0 ? Params.y : 0.15;
    float ring = 1.0 - smoothstep(0.0, width, abs(d - Progress));
    if (ring <= 0.001 || d > 1.0) {
        discard;
    }
    float strength = (Params.x > 0.0 ? Params.x : 18.0) * ring * (1.0 - Progress);
    vec2 screen = gl_FragCoord.xy / ScreenSize;
    vec2 offset = normalize(dir + 1e-5) * strength / ScreenSize;
    vec3 c = texture(SceneSampler, screen - offset).rgb;
    fragColor = vec4(c + vertexColor.rgb * ring * 0.06 * (1.0 - Progress), 1.0);
}
