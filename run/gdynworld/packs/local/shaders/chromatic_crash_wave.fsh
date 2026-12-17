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
    float tickProgress = clamp(Time, 0.0, 1.0);
    float radius = (1.0 - pow(1.0 - tickProgress, 2.0)) * Params.x;
    float gap = r - radius;
    float fade = 1.0 - smoothstep(0.65, 1.0, Progress);
    float edge = exp(-pow(abs(gap) * 15.0, 2.0));
    float wake = exp(-pow(abs(gap + 0.096) * 9.5, 2.0)) * smoothstep(0.04, 0.24, radius);
    if (max(edge, wake) * fade < 0.009) discard;
    vec2 normal = p / max(r, 0.022);
    vec2 size = max(ScreenSize, vec2(1.0));
    vec2 screen = gl_FragCoord.xy / size;
    float lift = (edge * sin(gap * 25.0 + 0.8) * 46.0 - wake * 15.0) * fade;
    vec2 refractOffset = normal * lift * clamp(size.y / 720.0, 0.67, 1.8) / size;
    vec3 warped = texture(SceneSampler, clamp(screen + refractOffset, 0.001, 0.999)).rgb;
    float turn = atan(normal.y, normal.x + 0.0001) * 0.15915494;
    vec3 hue = 0.56 + 0.44 * cos(6.28318 * (turn + Time * 0.31 + vec3(0.0, 0.66667, 0.33333)));
    float rim = exp(-pow(abs(gap) * 42.0, 2.0));
    vec3 color = mix(warped, mix(hue, vec3(1.0, 0.98, 0.95), rim * 0.60), 0.54 * rim + 0.18 * wake);
    fragColor = vec4(color, clamp(edge * 0.89 + wake * 0.32, 0.0, 0.95) * fade) * vertexColor;
}
