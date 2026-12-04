#version 150

in vec2 uv;
in vec4 vertexColor;

uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

vec3 spectrum(float phase) {
    return 0.57 + 0.43 * cos(6.2831853 * (phase + vec3(0.0, 0.666667, 0.333333)));
}

float stroke(float distance, float width) {
    float feather = clamp(fwidth(distance) * 0.65, 0.012, 0.036);
    return 1.0 - smoothstep(width, width + feather, abs(distance));
}

vec4 ritual(float r, float angle) {
    float fade = smoothstep(0.0, 0.17, Progress) * (1.0 - smoothstep(0.65, 1.0, Progress));
    float spin = angle + Time * 2.65;
    float wheel = stroke(r - 0.83, 0.013) + stroke(r - 0.75, 0.009) * 0.7;
    float copper = stroke(r - 0.43, 0.006) * (0.5 + 0.5 * sin(angle * 24.0 - Time * 5.0));
    float wedge = 1.0 - smoothstep(0.01, 0.085, abs(sin(spin * 15.0)));
    float runes = wedge * smoothstep(0.84, 0.88, r) * (1.0 - smoothstep(0.92, 0.95, r));
    float edges = cos(1.0471976) / cos(mod(spin, 2.0943951) - 1.0471976);
    float triangles = stroke(r - 0.68 * edges, 0.010);
    float inner = stroke(r - 0.53 * cos(1.0471976) / cos(mod(angle - Time * 1.8, 2.0943951) - 1.0471976), 0.007);
    float sector = mod(spin, 2.0943951) - 1.0471976;
    vec2 node = vec2(cos(sector), sin(sector)) * r - vec2(0.58, 0.0);
    float jewel = 1.0 - smoothstep(0.024, 0.062, abs(node.x) + abs(node.y) * 1.13);
    float spokes = stroke(sin(spin * 1.5), 0.035) * smoothstep(0.12, 0.23, r) * (1.0 - smoothstep(0.44, 0.57, r));
    vec3 hue = spectrum(Params.y + 0.065 * sin(angle * 3.0 + Time * 4.0));
    vec3 color = mix(vec3(0.92, 0.96, 1.0), hue, 0.34);
    float ink = wheel * 0.75 + copper + runes * 0.9 + triangles * 0.86 + inner * 0.65 + spokes * 0.40;
    color = mix(color, vec3(0.97, 1.0, 0.94), jewel * 0.8 + min(0.15, ink * 0.1));
    return vec4(color, clamp(ink + jewel, 0.0, 1.0) * fade);
}

vec4 orb(vec2 p, float r, float angle) {
    float radius = 0.44;
    float sphere = sqrt(max(0.0, 1.0 - dot(p, p) / (radius * radius)));
    float feather = clamp(fwidth(r) * 0.70, 0.015, 0.048);
    float shell = 1.0 - smoothstep(radius - feather, radius + feather, r);
    float coiling = angle * 2.0 + Time * 8.6 + r * 18.0 - sphere * 1.8;
    float ribbon = stroke(sin(coiling), 0.14) * sphere;
    float pearl = exp(-dot(p - vec2(-0.12, 0.13), p - vec2(-0.12, 0.13)) * 21.0);
    float rim = stroke(r - radius * 0.94, 0.015);
    vec3 hue = spectrum(Params.y + 0.075 * sin(coiling * 0.5 + Time * 2.0));
    vec3 color = mix(vec3(0.78, 0.86, 0.95), hue, 0.30 + 0.20 * ribbon);
    color = mix(color, vec3(1.0, 0.99, 0.96), clamp(pearl * 0.73 + ribbon * 0.35 + rim * 0.40, 0.0, 1.0));
    float alpha = shell * (0.72 + 0.28 * sphere);
    return vec4(color, alpha * smoothstep(0.0, 0.075, Time) * (1.0 - smoothstep(0.96, 1.0, Progress)));
}

vec4 burst(float r, float angle, bool ground) {
    float grow = 1.0 - pow(1.0 - Progress, 2.4);
    float fade = (1.0 - smoothstep(0.41, 1.0, Progress)) * smoothstep(0.0, 0.11, Progress);
    float wave = stroke(r - grow * 0.91, mix(0.063, 0.011, Progress));
    float echo = stroke(r - grow * 0.63, 0.014) * (0.54 + 0.46 * sin(angle * 9.0 + Time * 10.0));
    float beam = pow(0.5 + 0.5 * cos(angle * 9.0 + Time * 4.3), 11.0);
    float rays = beam * smoothstep(grow * 0.25, grow * 0.4 + 0.01, r)
            * (1.0 - smoothstep(grow * 0.65, grow * 0.91 + 0.01, r));
    float shard = stroke(r - grow * (0.57 + 0.18 * sin(angle * 7.0 + 0.9)), 0.03)
            * pow(0.5 + 0.5 * cos(angle * 13.0 - Time * 3.1), 8.0);
    float flash = ground ? 0.0 : exp(-r * (8.0 + Progress * 6.0)) * (1.0 - smoothstep(0.0, 0.32, Progress)) * 1.75;
    vec3 hue = spectrum(Params.y + 0.07 * sin(angle * 5.0 + r * 7.0 + Progress * 3.0));
    vec3 color = mix(vec3(0.87, 0.93, 1.0), hue, 0.40);
    color = mix(color, vec3(1.0, 0.98, 0.92), clamp(flash + shard * 0.60 + wave * 0.21, 0.0, 1.0));
    return vec4(color, clamp(wave * 0.81 + echo * 0.50 + rays * 0.87 + shard + flash, 0.0, 1.0) * fade);
}

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) discard;
    float angle = atan(p.y, p.x + 0.0001);
    int mode = int(Params.x + 0.5);
    vec4 color = mode == 0 ? ritual(r, angle) : mode == 1 ? orb(p, r, angle) : burst(r, angle, mode == 3);
    if (color.a < 0.01) discard;
    fragColor = color * vertexColor;
}
