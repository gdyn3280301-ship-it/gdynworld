#version 150

// 示例（服务端扭曲着色器，ID 是 server:lens）：放大镜 / 引力透镜，中心把背后的画面往里吸。
// 试：/lordera shader play server:lens 2 5 billboard
in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;

out vec4 fragColor;

void main() {
    vec2 dir = uv - 0.5;
    float d = length(dir) * 2.0;
    if (d > 1.0) {
        discard;
    }
    float pull = (1.0 - d) * (1.0 - d) * 40.0 * (0.8 + 0.2 * sin(Time * 3.0));
    vec2 screen = gl_FragCoord.xy / ScreenSize;
    vec3 c = texture(SceneSampler, screen - normalize(dir + 1e-5) * pull / ScreenSize).rgb;
    float rim = smoothstep(0.9, 1.0, d);
    fragColor = vec4(mix(c, vertexColor.rgb, rim * 0.6), 1.0);
}
