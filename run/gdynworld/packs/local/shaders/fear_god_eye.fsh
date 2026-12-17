#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float fade = smoothstep(0.0, 0.1, Progress) * (1.0 - smoothstep(0.8, 1.0, Progress));
    float r = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float iris = 1.0 - smoothstep(0.30, 0.90, r);
    float rays = 0.6 + 0.4 * sin(angle * 16.0 + Time * 2.4);
    float pupil = 1.0 - smoothstep(0.08, 0.30, length(vec2(p.x, p.y * 0.5)));
    float glow = exp(-r * r * 2.2);
    vec3 cyan = vec3(0.42, 0.92, 0.86);
    vec3 white = vec3(0.95, 1.0, 1.0);
    vec3 col = mix(cyan, white, smoothstep(0.35, 0.6, iris * rays)) * (0.75 + 0.25 * sin(Time * 3.0 + angle));
    col *= 1.0 - pupil * 0.85;
    float alpha = fade * (iris * 0.8 + glow * 0.35);
    if (alpha < 0.015) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
