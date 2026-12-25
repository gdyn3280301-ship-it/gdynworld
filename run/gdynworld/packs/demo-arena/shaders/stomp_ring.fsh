#version 150
#include <demo-lib>:common/ring.glsl

in vec2 uv;
in vec4 vertexColor;

uniform float Progress;

out vec4 fragColor;

void main() {
    float a = shockRing(uv, Progress, 0.18) * vertexColor.a;
    if (a <= 0.004) discard;
    fragColor = vec4(vertexColor.rgb, a);
}
