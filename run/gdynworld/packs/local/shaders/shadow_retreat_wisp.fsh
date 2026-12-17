#version 150

in vec2 uv;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float curl = 0.20 * sin(p.x * 5.6 - Time * 12.0) * (1.0 - uv.x);
    vec2 wake = vec2((p.x - 0.27) * 0.91, p.y - curl);
    float r = length(wake);
    float edge = smoothstep(0.28, 0.76, r);
    float plume = (1.0 - edge) * (1.0 - smoothstep(0.72, 1.0, abs(p.x)));
    float vein = pow(max(0.0, sin(wake.y * 13.0 + p.x * 9.0 + Time * 19.0)), 6.0);
    float veil = 1.0 - smoothstep(0.79, 1.0, abs(p.y));
    float shimmer = vein * edge * veil * plume;
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.83, 1.0, Progress));
    vec3 color = mix(vec3(0.034, 0.009, 0.021), vec3(0.81, 0.035, 0.13), min(1.0, shimmer * 3.2));
    fragColor = vec4(color, fade * (plume * 0.76 + shimmer * 0.26));
}
