#version 150

in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;

out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float radius = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float rim = 1.0 - smoothstep(0.012, 0.036, abs(radius - 0.54));
    float dashes = 0.42 + 0.58 * smoothstep(-0.1, 0.25, sin(angle * 6.0 + Time * 13.0));
    float fade = smoothstep(0.0, 0.14, Time) * (1.0 - smoothstep(0.72, 1.0, Progress));
    vec3 hue = 0.62 + 0.38 * cos(angle + Time * 3.9 + vec3(0.0, 4.18879, 2.0944));
    fragColor = vec4(hue, rim * dashes * fade) * vertexColor;
}
