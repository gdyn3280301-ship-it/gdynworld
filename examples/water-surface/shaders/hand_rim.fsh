#version 330
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D WorldDepthSampler;
uniform vec2 TargetSize;
out vec4 fragColor;

// 手持物阶段：DepthSampler 只有手（别处是 1），WorldDepthSampler 是画手之前的世界深度。
void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 scene = texture(SceneSampler, uv);
    float hand = texture(DepthSampler, uv).r;
    vec2 px = 1.0 / TargetSize;
    float around = 0.0;
    for (int i = 0; i < 4; i++) {
        vec2 o = vec2(i == 0 ? 2.0 : i == 1 ? -2.0 : 0.0, i == 2 ? 2.0 : i == 3 ? -2.0 : 0.0) * px;
        around += step(0.9999, texture(DepthSampler, uv + o).r);
    }
    float rim = hand < 0.9999 && around > 0.0 ? 1.0 : 0.0;
    float wall = 1.0 - smoothstep(0.90, 0.995, texture(WorldDepthSampler, uv).r);   // 贴墙时边更亮
    fragColor = vec4(mix(scene.rgb, vec3(1.0, 0.85, 0.4), rim * (0.45 + 0.5 * wall)), scene.a);
}
