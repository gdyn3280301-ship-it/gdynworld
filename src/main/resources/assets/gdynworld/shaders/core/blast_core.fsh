#version 150

// 内置：爆心。比白还亮很多：光影开着时带出泛光、压暗曝光，没开光影就是一团白光。
in vec2 uv;
in vec4 vertexColor;

uniform float Progress;

out vec4 fragColor;

void main() {
    float d = length(uv - 0.5) * 2.0;
    float left = pow(1.0 - Progress, 2.5);
    float core = exp(-d * d * 7.0) * smoothstep(1.0, 0.7, d) * left;
    if (core < 0.004) {
        discard;
    }
    fragColor = vec4(mix(vec3(1.0, 0.45, 0.15), vec3(1.0, 0.93, 0.8), core) * (1.0 + 3.0 * core), min(1.0, core * 1.6));
}
