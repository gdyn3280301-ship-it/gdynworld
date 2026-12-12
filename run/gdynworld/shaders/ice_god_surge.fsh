#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.7, 1.0, Progress));
    float spike = pow(0.5 + 0.5 * cos(angle * 4.0 + Time * 3.0), 12.0);
    float body = exp(-pow((r - (0.3 + spike * 0.4)) * 10.0, 2.0));
    float core = exp(-r * r * 3.0);
    vec3 col = mix(vec3(0.4, 0.7, 1.0), vec3(0.9, 0.97, 1.0), body + core * 0.5);
    float alpha = fade * (body * 0.9 + core * 0.4);
    if (alpha < 0.01) discard;
    fragColor = vec4(col, alpha) * vertexColor;
}
