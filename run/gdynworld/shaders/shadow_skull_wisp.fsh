#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) discard;
    float theta = atan(p.y, p.x + 0.0001);
    float fold = pow(max(0.0, sin(theta * 3.0 + r * 9.0 - Time * 9.0)), 3.0);
    float rim = exp(-pow((r - 0.61 - 0.065 * fold) * 7.6, 2.0));
    float haze = exp(-pow((r - 0.52) * 4.0, 2.0)) * smoothstep(0.10, 0.39, r);
    float taper = (1.0 - smoothstep(0.75, 1.0, r)) * (1.0 - smoothstep(0.86, 1.0, Progress));
    vec3 color = mix(vec3(0.065, 0.014, 0.034), vec3(0.71, 0.045, 0.13), rim * (0.32 + 0.44 * fold));
    fragColor = vec4(color, taper * (0.33 * haze + 0.30 * rim)) * vertexColor;
}
