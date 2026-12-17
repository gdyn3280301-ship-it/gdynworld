#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

float band(float distance, float sharpness) {
    float edge = distance * sharpness;
    return exp(-edge * edge);
}

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float radius = length(p);
    if (radius >= 1.0) discard;

    float angle = atan(p.y, p.x + 0.0001);
    float phase = Time * 2.6;
    float mask = 1.0 - smoothstep(0.96, 1.0, radius);
    float rim = band(radius - 0.947, 63.0);
    float innerRim = band(radius - 0.893, 95.0);
    float marks = innerRim * smoothstep(0.17, 0.77, cos(angle * 36.0));
    float crest = band(radius - 0.862 - 0.023 * sin(angle * 12.0), 57.0);
    float pulse = band(radius - mix(0.10, 0.90, fract(Time * 0.9)), 18.0);
    float course = 12.0 * radius - phase + 1.8 * sin(5.0 * angle + 3.1 * radius);
    float cross = 19.0 * radius + phase * 0.78 - 1.15 * sin(7.0 * angle - phase * 0.6);
    float veins = pow(max(0.0, cos(course)), 16.0) * (0.37 + 0.63 * max(0.0, cos(cross)));
    veins *= smoothstep(0.07, 0.22, radius) * (1.0 - smoothstep(0.77, 0.92, radius));
    float pool = 0.45 + 0.55 * (0.5 + 0.5 * cos(cross)) * (1.0 - radius * 0.54);
    float glow = clamp(rim * 0.91 + marks * 0.63 + crest * 0.29 + pulse * 0.26 + veins * 0.62, 0.0, 1.0);
    vec3 color = mix(vec3(0.19, 0.009, 0.026), vec3(1.0, 0.21, 0.30), glow);
    color += vec3(0.14, 0.022, 0.039) * marks;
    float fade = smoothstep(0.0, 0.08, Progress) * (1.0 - smoothstep(0.81, 1.0, Progress));
    float alpha = mask * fade * min(0.89, 0.28 * pool + 0.66 * glow);
    if (alpha < 0.012) discard;
    fragColor = vec4(color, alpha) * vertexColor;
}
