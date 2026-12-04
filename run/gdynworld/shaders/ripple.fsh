#version 150

// 示例（服务端着色器，ID 是 server:ripple）：一圈圈向外荡开的水波。改了保存，大约一秒后进服的玩家都会热编译成新版。
// 试：/lordera shader play server:ripple 4 3
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;

out vec4 fragColor;

void main() {
    float d = length(uv - 0.5) * 2.0;
    if (d > 1.0) {
        discard;
    }
    float waves = 0.5 + 0.5 * sin(d * 18.0 - Time * 8.0);
    float a = waves * (1.0 - d) * (1.0 - Progress) * vertexColor.a;
    fragColor = vec4(vertexColor.rgb * (0.7 + 0.3 * waves), a);
}
