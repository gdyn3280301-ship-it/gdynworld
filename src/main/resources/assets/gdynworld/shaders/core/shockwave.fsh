#version 150

// 内置：冲击波。一圈从中心向外扩散、越来越淡的环。Params.x = 环的粗细（0~1，默认 0.12）。
in vec2 uv;
in vec4 vertexColor;

uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float d = length(uv - 0.5) * 2.0;
    float width = Params.x > 0.0 ? Params.x : 0.12;
    float ring = 1.0 - smoothstep(0.0, width, abs(d - Progress));
    float a = ring * (1.0 - Progress) * vertexColor.a;
    if (a <= 0.004) {
        discard;
    }
    fragColor = vec4(vertexColor.rgb, a);
}
