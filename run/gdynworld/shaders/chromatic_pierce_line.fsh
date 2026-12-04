#version 150

in vec2 uv;
in vec4 vertexColor;

uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    float width = abs(uv.y * 2.0 - 1.0);
    float fade = 1.0 - smoothstep(0.28, 1.0, Progress);
    float edge = 1.0 - smoothstep(0.26, 0.98, width);
    float core = exp(-width * width * 22.0);
    float hue = Params.x + uv.x * 0.12 + width * 0.21;
    vec3 color = 0.62 + 0.38 * cos(6.2831853 * (hue + vec3(0.0, 0.666667, 0.333333)));
    color = mix(color, vec3(1.0, 0.98, 0.95), core * 0.89);
    fragColor = vec4(color, fade * edge) * vertexColor;
}
