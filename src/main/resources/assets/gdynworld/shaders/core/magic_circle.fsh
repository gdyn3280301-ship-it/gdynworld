#version 150

// 内置：法阵。两圈转动的环、中间的六芒星和一圈刻度，出现时从中心展开、结束前淡出。地面用。
// Params.x = 转速（默认 0.4 圈/秒）。
in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

float line(float v, float w) {
    return 1.0 - smoothstep(0.0, w, abs(v));
}

void main() {
    vec2 p = (uv - 0.5) * 2.0;
    float d = length(p);
    float grow = Progress > 0.0 ? smoothstep(0.0, 0.15, Progress) : 1.0;
    float fade = Progress > 0.0 ? 1.0 - smoothstep(0.8, 1.0, Progress) : 1.0;
    if (d > grow) {
        discard;
    }
    float speed = Params.x > 0.0 ? Params.x : 0.4;
    float a1 = atan(p.y, p.x) + Time * speed * 6.2831853;
    float a2 = atan(p.y, p.x) - Time * speed * 4.0;
    float ring = line(d - 0.95, 0.025) + line(d - 0.82, 0.015) + line(d - 0.4, 0.015);
    float ticks = line(d - 0.885, 0.05) * step(0.5, fract(a1 * 36.0 / 6.2831853)) ;
    float runes = line(d - 0.61, 0.07) * step(0.55, fract(a2 * 12.0 / 6.2831853)) * step(fract(a2 * 48.0 / 6.2831853), 0.7);
    // 六芒星：两个三角形的边
    float star = 0.0;
    for (int i = 0; i < 6; i++) {
        float ang = float(i) * 1.0471976 + Time * speed * 2.0;
        vec2 n = vec2(cos(ang), sin(ang));
        star += line(dot(p, n) - 0.4, 0.012) * step(d, 0.82);
    }
    float glow = exp(-d * 3.0) * 0.25;
    float a = clamp(ring + ticks * 0.8 + runes * 0.9 + star * 0.7 + glow, 0.0, 1.0) * fade * vertexColor.a;
    if (a <= 0.004) {
        discard;
    }
    fragColor = vec4(vertexColor.rgb * (1.0 + ring * 0.5), a);
}
