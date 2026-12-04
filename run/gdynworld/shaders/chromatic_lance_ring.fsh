#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
uniform vec4 Params;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float radius = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float wave = sin(angle * 5.0 - Time * 10.0 + Params.w * 9.0);
    float distance = abs(radius - 0.68 - wave * 0.027);
    float ring = exp(-pow(distance * 20.0, 2.0));
    float bloom = exp(-pow(distance * 5.2, 2.0)) * (1.0 - smoothstep(0.84, 1.0, radius));
    float hue = angle * 0.15915494 + Params.w * 1.14 - Time * 0.43;
    vec3 tint = 0.61 + 0.39 * cos(6.28318 * (hue + vec3(0.0, 0.66667, 0.33333)));
    vec3 color = mix(vec3(0.93, 0.97, 1.0), tint, 0.39 + ring * 0.17);
    float fade = smoothstep(Params.w * 0.18, Params.w * 0.18 + 0.10, Progress) * (1.0 - smoothstep(0.40, 1.0, Progress));
    fragColor = vec4(color, (ring * 0.62 + bloom * 0.32) * fade) * vertexColor;
}
