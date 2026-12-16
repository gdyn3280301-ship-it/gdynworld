#version 150
uniform sampler2D SceneSampler;
uniform vec2 TargetSize;
uniform vec4 Params;   // x = sRGB bright threshold
out vec4 fragColor;

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec2 d = 0.25 / TargetSize;
    vec3 sum = vec3(0.0);
    for (int y = -1; y <= 1; y += 2) {
        for (int x = -1; x <= 1; x += 2) {
            vec3 c = texture(SceneSampler, uv + vec2(x, y) * d).rgb;
            float peak = max(max(c.r, c.g), c.b);
            sum += pow(max(c, 0.0), vec3(2.2)) * smoothstep(Params.x, Params.x + 0.30, peak);
        }
    }
    fragColor = vec4(sum * 0.25, 1.0);
}
