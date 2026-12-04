#version 150

// 内置扭曲：漩涡。背后的画面绕中心转着往里吸（蓄力、黑洞、传送门）。公告板或地面。
// Params.x = 扭转角度（弧度，默认 2.5），Params.y = 转速（默认 1）。
in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    vec2 p = uv - 0.5;
    float d = length(p) * 2.0;
    if (d > 1.0) {
        discard;
    }
    float twist = (Params.x > 0.0 ? Params.x : 2.5) * pow(1.0 - d, 2.0);
    float fade = Progress > 0.0 ? 1.0 - smoothstep(0.8, 1.0, Progress) : 1.0;
    float ang = twist * fade + Time * (Params.y > 0.0 ? Params.y : 1.0) * (1.0 - d);
    vec2 rotated = vec2(p.x * cos(ang) - p.y * sin(ang), p.x * sin(ang) + p.y * cos(ang));
    vec2 offsetUv = (rotated - p) * (1.0 - d * 0.3);
    vec2 screen = gl_FragCoord.xy / ScreenSize;
    vec3 c = texture(SceneSampler, screen + offsetUv * 0.15).rgb;
    float core = exp(-d * 6.0) * fade;
    fragColor = vec4(mix(c, vertexColor.rgb, core * 0.8), 1.0);
}
