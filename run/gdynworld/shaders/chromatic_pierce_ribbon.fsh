#version 150

in vec2 uv;
in vec4 vertexColor;
in float along;

uniform float Time;
uniform float Progress;

out vec4 fragColor;

void main() {
    float cross = uv.y * 2.0 - 1.0;
    float edge = 1.0 - smoothstep(0.72, 1.0, abs(cross));
    float spine = exp(-cross * cross * 57.0);
    float folds = 0.5 + 0.5 * sin(cross * 17.0 - along * 2.75 - Time * 7.0);
    float thread = pow(folds, 9.0) * (0.35 + 0.65 * abs(cross));
    float phase = along * 0.14 + cross * 0.32 - Time * 0.42;
    vec3 hue = 0.60 + 0.40 * cos(6.2831853 * (phase + vec3(0.0, 0.666667, 0.333333)));
    vec3 color = mix(hue, vec3(0.99, 0.99, 1.0), max(spine * 0.77, thread * 0.41));
    float close = smoothstep(0.68, 1.0, Progress);
    float taper = 1.0 - smoothstep(0.08, 1.0, along / 14.0 + close);
    float fade = (1.0 - smoothstep(0.46, 1.0, Progress)) * mix(1.0, taper, close);
    float alpha = edge * fade * (0.25 + 0.51 * spine + 0.31 * thread);
    fragColor = vec4(color, alpha) * vertexColor;
}
