#version 150
uniform sampler2D SceneSampler;
uniform sampler2D Bloom;
uniform sampler2D Rays;
uniform vec2 TargetSize;
uniform vec4 Params;   // x = bloom, y = rays, z = vignette, w = anamorphic streak
uniform vec4 Grade;    // x = exposure, y = contrast, z = saturation, w = grain
uniform vec3 SunDir;
uniform mat4 SceneViewProjMat;
uniform float Time;
out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec2 centered = uv - 0.5;
    float aspect = TargetSize.x / TargetSize.y;

    vec3 base = texelFetch(SceneSampler, ivec2(gl_FragCoord.xy), 0).rgb;
    float ca = 0.0024 * dot(centered, centered);
    vec3 scene = vec3(
            texture(SceneSampler, uv + centered * ca).r,
            base.g,
            texture(SceneSampler, uv - centered * ca).b);
    vec3 linear = pow(max(scene, 0.0), vec3(2.2));

    vec3 bloom = texture(Bloom, uv).rgb;
    vec3 rays = texture(Rays, uv).rgb;
    vec3 streak = (texture(Bloom, uv + vec2(0.012, 0.0)).rgb
            + texture(Bloom, uv - vec2(0.012, 0.0)).rgb
            + texture(Bloom, uv + vec2(0.036, 0.0)).rgb
            + texture(Bloom, uv - vec2(0.036, 0.0)).rgb) * 0.25;

    float night = 1.0 - smoothstep(-0.25, 0.05, SunDir.y);
    vec3 bloomColor = mix(vec3(1.08, 0.92, 0.72), vec3(0.66, 0.80, 1.08), night);
    vec3 rayColor = mix(vec3(1.10, 0.90, 0.65), vec3(0.68, 0.80, 1.06), night);

    linear += bloom * Params.x * bloomColor;
    linear += streak * Params.w * bloomColor;
    linear += rays * Params.y * rayColor;

    // Sun/moon lens flare. The rays buffer at the light position doubles as a visibility mask.
    vec3 body = SunDir.y > 0.0 ? SunDir : -SunDir;
    vec4 clip = SceneViewProjMat * vec4(body, 0.0);
    if (clip.w > 0.0001) {
        vec2 light = clip.xy / clip.w * 0.5 + 0.5;
        float onScreen = step(0.0, light.x) * step(light.x, 1.0)
                * step(0.0, light.y) * step(light.y, 1.0);
        float visibility = texture(Rays, clamp(light, vec2(0.0), vec2(1.0))).r;
        float flare = smoothstep(0.01, 0.12, visibility) * onScreen;
        vec3 flareColor = mix(vec3(1.0, 0.62, 0.30), vec3(0.55, 0.72, 1.0), night);
        float line = exp(-abs(uv.y - light.y) * 150.0) * exp(-abs(uv.x - light.x) * 3.0);
        vec3 lens = flareColor * line * 0.30;
        vec2 toCenter = vec2(0.5) - light;
        for (int i = 1; i <= 3; i++) {
            float k = 0.45 * float(i);
            vec2 ghost = light + toCenter * k;
            float radius = 0.012 + 0.012 * float(i);
            float disk = 1.0 - smoothstep(radius * 0.35, radius,
                    length((uv - ghost) * vec2(aspect, 1.0)));
            lens += flareColor * disk * (0.11 - 0.025 * float(i));
        }
        lens += flareColor * exp(-length((uv - light) * vec2(aspect, 1.0)) * 7.0) * 0.08;
        linear += lens * flare;
    }

    linear *= Grade.x;
    vec3 mapped = linear * (2.51 * linear + 0.03)
            / (linear * (2.43 * linear + 0.59) + 0.14);
    vec3 result = pow(clamp(mapped, 0.0, 1.0), vec3(1.0 / 2.2));
    result = (result - 0.5) * Grade.y + 0.5;
    float luma = dot(result, vec3(0.2126, 0.7152, 0.0722));
    result = mix(vec3(luma), result, Grade.z);

    vec3 shadows = mix(vec3(0.95, 0.98, 1.06), vec3(0.92, 0.94, 1.10), night);
    vec3 highlights = mix(vec3(1.06, 0.98, 0.86), vec3(0.96, 0.99, 1.08), night);
    result *= mix(shadows, highlights, smoothstep(0.15, 0.75, luma));

    float vig = smoothstep(0.25, 1.10, length(centered * vec2(aspect, 1.0)));
    result *= 1.0 - Params.z * vig;

    float grain = (hash(gl_FragCoord.xy + vec2(Time * 37.0, Time * 13.0)) - 0.5) * Grade.w;
    result += grain;
    float amount = smoothstep(0.0, 0.45, Time);
    fragColor = vec4(clamp(mix(base, result, amount), 0.0, 1.0), 1.0);
}
