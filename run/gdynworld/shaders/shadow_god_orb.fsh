#version 150

in vec2 uv;
in float turn;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) discard;
    float theta = atan(p.y, p.x + 0.0001);
    float wave = sin(theta * 3.0 - r * 11.5 + turn * 1.7);
    float shell = abs(r - (0.48 + 0.045 * wave));
    float rim = exp(-shell * shell * 220.0);
    float core = 1.0 - smoothstep(0.42, 0.54, r + 0.027 * wave);
    float aura = exp(-r * r * 4.4) * (1.0 - smoothstep(0.68, 1.0, r));
    float streak = pow(max(0.0, sin(theta * 2.0 + r * 9.0 - Time * 14.0)), 4.0);
    vec3 color = mix(vec3(0.028, 0.012, 0.036), vec3(0.75, 0.029, 0.15),
                     min(0.86, rim * (0.45 + 0.30 * streak) + aura * 0.29 * (1.0 - core)));
    float fade = smoothstep(0.0, 0.075, Progress) * (1.0 - smoothstep(0.83, 1.0, Progress));
    float alpha = fade * min(0.93, 0.80 * core + 0.33 * rim + 0.33 * aura);
    fragColor = vec4(color, alpha);
}
