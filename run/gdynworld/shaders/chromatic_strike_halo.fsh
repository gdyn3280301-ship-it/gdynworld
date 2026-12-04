#version 150

in vec2 uv;
in vec4 vertexColor;

uniform sampler2D SceneSampler;
uniform vec2 ScreenSize;
uniform float Time;
uniform float Progress;
uniform vec4 Params;

out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    if (r >= 1.0) discard;
    float fade = smoothstep(0.0, 0.09, Time) * (1.0 - smoothstep(0.90, 1.0, Progress));
    float angle = atan(p.y, p.x + 0.0001);
    float pulse = 0.73 + 0.27 * cos(angle * 3.0 + r * 18.0 - Time * 11.0);
    float field = smoothstep(0.13, 0.31, r) * (1.0 - smoothstep(0.44, 0.96, r));
    vec2 normal = p / max(r, 0.04);
    vec2 tangent = vec2(-normal.y, normal.x);
    vec2 size = max(ScreenSize, vec2(1.0));
    vec2 screen = gl_FragCoord.xy / size;
    float scale = clamp(size.y / 720.0, 0.65, 1.75);
    vec2 offset = (normal * (15.0 + 18.0 * pulse) + tangent * (9.0 + 5.0 * pulse)) * field * fade * scale / size;
    vec3 scene = texture(SceneSampler, clamp(screen - offset, 0.001, 0.999)).rgb;
    float spill = exp(-pow(r * 2.25, 2.0)) * (1.0 - smoothstep(0.63, 1.0, r));
    vec3 hue = 0.66 + 0.34 * cos(6.2831853 * (Params.x + vec3(0.0, 0.666667, 0.333333)));
    vec3 pale = mix(vec3(0.91, 0.96, 1.0), hue, 0.22);
    vec3 color = mix(scene, pale, min(1.0, spill * 0.93));
    fragColor = vec4(color, clamp(field * 0.78 + spill * 0.36, 0.0, 1.0) * fade) * vertexColor;
}
