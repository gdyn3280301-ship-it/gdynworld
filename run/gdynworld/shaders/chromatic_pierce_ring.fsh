#version 150

in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float angle = atan(p.y, p.x + 0.0001);
    float turn = angle + Time * (8.0 + 3.0 * Params.x);
    float radius = mix(0.91, 0.66, smoothstep(0.0, 0.43, Progress));
    float distance = abs(length(p) - radius - 0.044 * sin(turn * 3.0 + Params.x * 6.2831853));
    float ring = 1.0 - smoothstep(0.013, 0.064, distance);
    float knot = pow(0.5 + 0.5 * cos(turn * 4.0), 9.0);
    float halo = 1.0 - smoothstep(0.07, 0.15, distance);
    float hue = angle * 0.15915494 + Time * 0.74 + Params.x;
    vec3 color = 0.59 + 0.41 * cos(6.2831853 * (hue + vec3(0.0, 0.666667, 0.333333)));
    color = mix(color, vec3(1.0, 0.98, 0.95), knot * 0.62);
    float fade = smoothstep(0.0, 0.09, Progress) * (1.0 - smoothstep(0.55, 1.0, Progress));
    float alpha = fade * (ring * (0.66 + 0.29 * knot) + halo * 0.12);
    fragColor = vec4(color, clamp(alpha, 0.0, 1.0)) * vertexColor;
}
