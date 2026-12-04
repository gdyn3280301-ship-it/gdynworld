#version 150
flat in vec4 points[5];
flat in float finishing;
in vec4 vertexColor;
out vec4 fragColor;

void main() {
    float strongest = 0.0;
    float selectedDepth = 1.0;
    for (int i = 0; i < 4; ++i) {
        vec4 from = points[i];
        vec4 to = points[i + 1];
        if (from.w < 0.0 || to.w < 0.0) continue;
        vec2 segment = to.xy - from.xy;
        float lengthSquared = dot(segment, segment);
        float t = clamp(dot(gl_FragCoord.xy - from.xy, segment) / max(lengthSquared, 0.0001), 0.0, 1.0);
        float along = (float(i) + t) / 4.0;
        float width = max(0.6, mix(from.w, to.w, t) * mix(0.56, 0.16, along));
        // Filter narrow trails in pixel space and preserve their brightness as coverage shrinks.
        float filteredWidth = sqrt(width * width + 0.65 * 0.65);
        float ratio = length(gl_FragCoord.xy - mix(from.xy, to.xy, t)) / filteredWidth;
        float coverage = width / filteredWidth * smoothstep(0.0, 0.25, lengthSquared);
        float strength = exp(-ratio * ratio * 2.5) * coverage * (1.0 - smoothstep(0.05, 1.0, along)) * 0.72;
        if (strength > strongest) {
            strongest = strength;
            selectedDepth = mix(from.z, to.z, t);
        }
    }
    vec3 tint = mix(vec3(0.96, 0.97, 1.0), vertexColor.rgb, 0.55);
    vec3 tailColor = tint * strongest;
    vec4 center = points[0];
    float ball = 0.0;
    float halo = 0.0;
    vec3 orb = tint;
    if (center.w > 0.0) {
        vec2 offset = (gl_FragCoord.xy - center.xy) / center.w;
        float r = length(offset);
        float feather = max(0.025, 0.75 / center.w);
        ball = 1.0 - smoothstep(1.0 - feather, 1.0 + feather, r);
        halo = (exp(-r * r * 0.74) * 0.70 + exp(-r * r * 1.8) * 0.30)
                * (1.0 - smoothstep(1.65, 3.15, r));
        float pearl = exp(-dot(offset + vec2(0.28, -0.23), offset + vec2(0.28, -0.23)) * 2.2);
        orb = mix(tint, vec3(1.0, 0.99, 0.96), pearl * 0.78);
    }
    float headAlpha = clamp(ball * 0.91 + halo * 0.60, 0.0, 1.0);
    float alpha = headAlpha + strongest * (1.0 - headAlpha);
    if (alpha * finishing < 0.012) discard;
    gl_FragDepth = headAlpha > 0.03 ? center.z : selectedDepth;
    fragColor = vec4((orb * headAlpha + tailColor * (1.0 - headAlpha)) / alpha, alpha * finishing);
}
