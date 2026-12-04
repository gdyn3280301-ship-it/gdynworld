#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Progress;
uniform vec4 Params;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float growth = mix(0.14, 0.89, 1.0 - pow(1.0 - Progress, 2.35));
    float fade = pow(1.0 - smoothstep(0.08, 1.0, Progress), 1.26);
    float angle = atan(p.y, p.x + 0.0001);
    float ripple = exp(-pow(abs(r - growth) * mix(25.0, 8.0, Progress), 2.0));
    float bloom = exp(-r * r * 3.0 / (growth * growth));
    float fragments = pow(0.5 + 0.5 * cos(angle * 7.0 + Params.x * 6.28318), 10.0) * ripple;
    vec3 hue = 0.58 + 0.42 * cos(6.28318 * (Params.x + vec3(0.0, 0.66667, 0.33333)));
    vec3 color = mix(hue, vec3(0.97, 0.99, 1.0), 0.26 + 0.67 * Progress);
    float alpha = clamp(0.64 * ripple + 0.61 * bloom + 0.35 * fragments, 0.0, 1.0) * fade;
    fragColor = vec4(color, alpha) * vertexColor;
}
