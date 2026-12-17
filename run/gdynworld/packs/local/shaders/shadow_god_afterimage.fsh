#version 150

in vec2 uv;
in float wave;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

float block(vec2 point, vec2 center, vec2 halfSize) {
    vec2 q = abs(point - center) - halfSize;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0);
}

void main() {
    vec2 p = uv * 2.0 - 1.0;
    p.x += 0.027 * sin(p.y * 13.0 - Time * 6.0 + wave);
    float head = block(p, vec2(0.0, 0.58), vec2(0.26, 0.19));
    float torso = block(p, vec2(0.0, 0.07), vec2(0.32, 0.32));
    float arms = block(vec2(abs(p.x), p.y), vec2(0.455, 0.08), vec2(0.108, 0.28));
    float legs = block(vec2(abs(p.x), p.y), vec2(0.17, -0.49), vec2(0.13, 0.29));
    float distanceToBody = min(min(head, torso), min(arms, legs));
    float body = 1.0 - smoothstep(-0.045, 0.052, distanceToBody);
    float edge = exp(-distanceToBody * distanceToBody * 990.0);
    float haze = exp(-max(distanceToBody, 0.0) * 24.0) * 0.16;
    float ripple = 0.77 + 0.23 * sin(p.y * 17.3 - Time * 11.0 + wave);
    float fade = smoothstep(0.0, 0.12, Progress) * (1.0 - smoothstep(0.80, 1.0, Progress));
    float eyes = 1.0 - smoothstep(0.017, 0.046, block(vec2(abs(p.x), p.y), vec2(0.11, 0.60), vec2(0.043, 0.017)));
    float alpha = fade * ripple * (body * 0.32 + edge * 0.26 + haze + eyes * 0.22);
    if (alpha < 0.009) discard;
    vec3 color = mix(vec3(0.055, 0.018, 0.038), vec3(0.72, 0.049, 0.19), max(edge * 0.80, eyes));
    fragColor = vec4(color, min(alpha, 0.63));
}
