#version 150
in vec2 uv;
in vec4 vertexColor;
uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    const float TAU = 6.2831853;
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) discard;
    float angle = atan(p.y, p.x + 0.0001);
    float rim = exp(-pow(abs(r - 0.895) * 26.0, 2.0));
    float halo = exp(-pow(abs(r - 0.89) * 9.6, 2.0)) * (1.0 - smoothstep(0.94, 1.0, r));
    float interior = 1.0 - smoothstep(0.79, 0.94, r);
    float swirl = sin(angle * 4.0 - r * 26.0 + Time * 7.0);
    float wisps = pow(0.5 + 0.5 * swirl, 6.0) * smoothstep(0.16, 0.77, r);
    float fade = smoothstep(0.0, 0.035, Progress) * (1.0 - smoothstep(0.82, 1.0, Progress));
    vec2 size = max(ScreenSize, vec2(1.0));
    vec2 tangent = vec2(-p.y, p.x);
    vec2 offset = (tangent * (31.0 + 27.0 * swirl) - p * (9.0 + 8.0 * cos(r * 16.0 - Time * 6.0)))
            * interior * fade * clamp(size.y / 720.0, 0.65, 1.8) / size;
    vec3 scene = texture(SceneSampler, clamp(gl_FragCoord.xy / size + offset, 0.001, 0.999)).rgb;
    vec3 hue = 0.59 + 0.41 * cos(TAU * (angle / TAU + r * 0.23 - Time * 0.17 + vec3(0.0, 0.666667, 0.333333)));
    vec3 tint = mix(vec3(0.92, 0.97, 1.0), hue, 0.54 + rim * 0.22);
    vec3 color = mix(scene * 0.81, tint, clamp(rim * 0.97 + halo * 0.48 + wisps * 0.34 + 0.12, 0.0, 1.0));
    float alpha = clamp(0.49 * interior + 0.74 * rim + 0.34 * halo, 0.0, 0.98) * fade;
    fragColor = vec4(color, alpha) * vertexColor;
}
