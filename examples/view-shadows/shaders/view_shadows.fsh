#version 330
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform sampler2D Cascade0Depth;   // 三个视图在同一张图集里，三个采样器绑的是同一张纹理
uniform sampler2D Cascade1Depth;
uniform sampler2D Cascade2Depth;
uniform vec2 TargetSize;
uniform float Mode;
uniform mat4 InvProjMat;
uniform mat4 InvViewMat;
uniform mat4 Cascade0Matrix;
uniform mat4 Cascade1Matrix;
uniform mat4 Cascade2Matrix;
uniform vec4 Cascade0Region;
uniform vec4 Cascade1Region;
uniform vec4 Cascade2Region;
uniform vec4 Cascade0Info;
uniform vec4 Cascade1Info;
uniform vec4 Cascade2Info;
out vec4 fragColor;

// 落在这一级里返回 1 亮 / 0 暗，不在里面返回 -1。
float lit(sampler2D atlas, mat4 m, vec4 region, vec4 info, vec3 rel) {
    if (info.x < 0.5) return -1.0;
    vec4 clip = m * vec4(rel, 1.0);
    vec3 ndc = clip.xyz / clip.w;
    if (any(greaterThan(abs(ndc), vec3(0.98)))) return -1.0;
    vec2 uv = mix(region.xy, region.zw, ndc.xy * 0.5 + 0.5);
    float depth = ndc.z * 0.5 + 0.5;
    float texel = 1.0 / info.w;
    float sum = 0.0;
    for (int x = -1; x <= 1; x++)
        for (int y = -1; y <= 1; y++)
            sum += depth - 0.0015 <= texture(atlas, uv + vec2(x, y) * texel).r ? 1.0 : 0.0;
    return sum / 9.0;
}

void main() {
    vec2 uv = gl_FragCoord.xy / TargetSize;
    vec4 scene = texture(SceneSampler, uv);
    if (Mode > 1.5) {   // 右下角看图集
        vec2 corner = (gl_FragCoord.xy - vec2(TargetSize.x - 260.0, 4.0)) / 256.0;
        if (all(greaterThanEqual(corner, vec2(0.0))) && all(lessThan(corner, vec2(1.0)))) {
            float d = texture(Cascade0Depth, corner).r;
            fragColor = vec4(vec3(pow(d, 32.0)), 1.0);
            return;
        }
        fragColor = scene;
        return;
    }
    float z = texture(DepthSampler, uv).r;
    if (z >= 1.0) { fragColor = scene; return; }   // 天空
    vec4 view = InvProjMat * vec4(vec3(uv, z) * 2.0 - 1.0, 1.0);
    vec3 rel = mat3(InvViewMat) * (view.xyz / view.w);   // 相对主相机的世界位置
    float l = lit(Cascade0Depth, Cascade0Matrix, Cascade0Region, Cascade0Info, rel);
    int level = 0;
    if (l < 0.0) { l = lit(Cascade1Depth, Cascade1Matrix, Cascade1Region, Cascade1Info, rel); level = 1; }
    if (l < 0.0) { l = lit(Cascade2Depth, Cascade2Matrix, Cascade2Region, Cascade2Info, rel); level = 2; }
    if (l < 0.0) { fragColor = scene; return; }
    if (Mode > 0.5) {
        vec3 tint = level == 0 ? vec3(1, 0.3, 0.3) : level == 1 ? vec3(0.3, 1, 0.3) : vec3(0.3, 0.4, 1);
        fragColor = vec4(mix(scene.rgb, scene.rgb * tint, 0.5), scene.a);
        return;
    }
    fragColor = vec4(scene.rgb * mix(0.55, 1.0, l), scene.a);
}
