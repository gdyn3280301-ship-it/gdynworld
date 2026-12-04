#version 150

in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

vec3 pastel(float phase) {
    vec3 tint = 0.62 + 0.38 * cos(6.2831853 * (phase + vec3(0.0, 0.666667, 0.333333)));
    return mix(vec3(0.95, 0.98, 1.0), tint, 0.46);
}

vec4 marker(bool afterFlash) {
    vec2 p = uv * 2.0 - 1.0;
    float radius = length(p);
    float angle = atan(p.y, p.x + 0.0001);
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.67, 1.0, Progress));
    float target = afterFlash ? mix(0.15, 0.87, smoothstep(0.0, 0.56, Progress)) : 0.67;
    float ring = exp(-pow(abs(radius - target) * (afterFlash ? 22.0 : 29.0), 2.0));
    float knots = 0.53 + 0.47 * cos(angle * 6.0 - Time * 8.0);
    float pin = exp(-dot(p, p) * 35.0) * (afterFlash ? 0.55 : 0.34 + 0.40 * Progress);
    float spill = exp(-radius * radius * 5.2) * (1.0 - smoothstep(0.78, 0.98, radius));
    vec3 tint = pastel(Params.x + 0.08 * sin(angle * 2.0 - Time * 3.0));
    vec3 color = mix(tint, vec3(1.0, 0.99, 0.96), pin * 0.72);
    return vec4(color, fade * clamp(ring * knots + pin + spill * 0.22, 0.0, 0.93));
}

vec4 shaft() {
    float x = uv.x;
    float r = abs(uv.y * 2.0 - 1.0);
    float head = smoothstep(0.0, 0.15, Progress);
    float tail = 0.89 * smoothstep(0.55, 1.0, Progress);
    float reveal = (1.0 - smoothstep(head - 0.07, head, x)) * smoothstep(tail - 0.025, tail + 0.07, x);
    float fade = 1.0 - smoothstep(0.46, 1.0, Progress);
    float tip = 0.60 + 0.40 * (1.0 - smoothstep(0.67, 1.0, x));
    float core = exp(-pow(r * 8.8 / tip, 2.0));
    float blur = exp(-pow(r * 3.1, 2.0)) * (1.0 - smoothstep(0.78, 0.99, r));
    float spark = pow(0.5 + 0.5 * cos((x - Time * 1.45) * 32.0 + Params.x * 6.2831853), 14.0);
    vec3 tint = pastel(Params.x + x * 0.54 - Time * 0.44);
    vec3 color = mix(tint, vec3(1.0, 0.99, 0.97), core * 0.89);
    float alpha = clamp(core * (0.86 + 0.14 * spark) + blur * (0.37 + 0.22 * spark), 0.0, 1.0);
    return vec4(color, alpha * reveal * fade);
}

void main() {
    int mode = int(Params.y + 0.5);
    vec4 color = mode == 0 ? shaft() : marker(mode == 2);
    if (color.a < 0.009) discard;
    fragColor = color * vertexColor;
}
