#version 150

// 内置：斩击弧光。一道月牙形的刀光从一边扫到另一边，尾巴拖着淡出。地面（横扫）或公告板都行；放的时间短（0.2~0.4 秒）。
// Params.x = 弧的张角（0~1，默认 0.6 = 大约 216 度）。
in vec2 uv;
in vec4 vertexColor;

uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    vec2 p = (uv - 0.5) * 2.0;
    float d = length(p);
    float ang = (atan(p.y, p.x) / 6.2831853) + 0.5;   // 0~1
    float span = Params.x > 0.0 ? Params.x : 0.6;
    float head = Progress * span + (1.0 - span) * 0.5;
    float tail = head - span * 0.5;
    float along = smoothstep(tail, head, ang) * step(ang, head);
    float band = 1.0 - smoothstep(0.0, 0.12 * along + 0.01, abs(d - 0.8));
    float a = band * along * (1.0 - Progress * 0.5) * vertexColor.a;
    if (a <= 0.004) {
        discard;
    }
    fragColor = vec4(mix(vertexColor.rgb, vec3(1.0), along * band * 0.6), a);
}
