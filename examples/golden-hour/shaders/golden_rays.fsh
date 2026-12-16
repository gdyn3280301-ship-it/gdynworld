#version 150
uniform sampler2D Source;
uniform vec2 TargetSize;
uniform vec3 SunDir;
uniform mat4 SceneViewProjMat;
out vec4 fragColor;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec3 body = SunDir.y > 0.0 ? SunDir : -SunDir;
    vec4 clip = SceneViewProjMat * vec4(body, 0.0);
    if (clip.w <= 0.0001) {
        fragColor = vec4(0.0);
        return;
    }
    vec2 light = clip.xy / clip.w * 0.5 + 0.5;
    if (any(lessThan(light, vec2(-0.25))) || any(greaterThan(light, vec2(1.25)))) {
        fragColor = vec4(0.0);
        return;
    }

    const int STEPS = 18;
    float jitter = hash(gl_FragCoord.xy);
    vec3 sum = vec3(0.0);
    for (int i = 0; i < STEPS; i++) {
        float f = (float(i) + jitter) / float(STEPS);
        vec2 p = clamp(uv + (light - uv) * f, vec2(0.0), vec2(1.0));
        sum += texture(Source, p).rgb;
    }
    fragColor = vec4(sum / float(STEPS), 1.0);
}
