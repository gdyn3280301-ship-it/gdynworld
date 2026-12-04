#version 150

in vec2 uv;
in float along;
in float opened;
in float isCurtain;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    float cross = uv.y * 2.0 - 1.0;
    float vein = sin(along * 7.4 + uv.y * 18.0 - Time * 6.9 + 1.7 * sin(along * 2.22 + uv.y * 13.7));
    float fibres = pow(max(0.0, vein), 5.0);
    float seam = exp(-cross * cross * 12.0);
    float inkEdge = 1.0 - smoothstep(0.52, 1.0, abs(cross + 0.10 * vein));
    float height = 0.90 + 0.052 * sin(along * 3.17 + Time * 3.9) + 0.026 * vein;
    float paper = 1.0 - smoothstep(height - 0.06, height + 0.06, uv.y);
    float tornEdge = exp(-pow((uv.y - height) * 13.0, 2.0));
    float flare = isCurtain * (1.0 - smoothstep(0.24, 0.51, Progress));
    float root = exp(-uv.y * uv.y * 43.0);
    float crimson = mix(fibres * 0.23 * (1.0 - seam), 0.20 * fibres + tornEdge * 0.64 + root * 0.24, opened);
    crimson += flare * opened * (tornEdge * 0.22 + root * 0.31);
    vec3 shadow = vec3(0.015, 0.009, 0.019);
    vec3 blood = vec3(0.61, 0.025, 0.072);
    float opacity = mix(inkEdge * (0.73 + seam * 0.24), paper * (0.88 + fibres * 0.10) + tornEdge * 0.10, opened);
    opacity *= isCurtain > 0.5 ? (1.0 - smoothstep(0.65, 1.0, Progress)) : smoothstep(0.0, 0.07, Progress);
    if (opacity < 0.012) discard;
    fragColor = vec4(mix(shadow, blood, min(crimson, 1.0)), min(opacity, 0.97));
}
