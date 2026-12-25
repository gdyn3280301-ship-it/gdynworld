// 一层有厚度的云，在 CelNoise（64 格无缝三维噪声：红 团块，绿 碎边，蓝 哪里有云）里走。
#ifndef CELESTIAL_CLOUD
#define CELESTIAL_CLOUD
#moj_import <gdynworld:celestial/common.glsl>
uniform sampler3D CelNoise;
uniform vec4 Cloud;         // 云底高度、厚度、晴的时候多少地方没云、有没有这层云
uniform vec4 CloudDrift;    // 已经飘了多远（格，对周期取余），镜头的水平位置也算在里面

float cel_cloud_cover(vec2 p, float lod) {
    float c = textureLod(CelNoise, vec3(p / 5200.0, 0.31), lod).b;
    return smoothstep(Cloud.z, Cloud.z + 0.30, c);
}

// p 是相对镜头的位置，y 是世界高度
float cel_cloud_density(vec3 p, bool fine) {
    float h = (p.y - Cloud.x) / Cloud.y;
    if (h <= 0.0 || h >= 1.0) return 0.0;
    vec2 at = p.xz + CloudDrift.xy;
    float cover = cel_cloud_cover(at, 0.0);
    if (cover <= 0.01) return 0.0;
    // 云底平，云顶圆；云多的地方长得高
    float shape = smoothstep(0.0, 0.10, h) * smoothstep(1.0, 0.30, h / (0.35 + 0.65 * cover));
    float d = textureLod(CelNoise, vec3(at.x, p.y * 1.3, at.y) / 620.0, 0.0).r * shape - (1.0 - cover) * 0.75 - 0.16;
    if (d <= 0.0) return 0.0;
    if (fine) d -= textureLod(CelNoise, vec3(at.x + CloudDrift.z, p.y, at.y) / 131.0, 0.0).g * 0.22 * (1.0 - clamp(d * 1.6, 0.0, 1.0));
    return clamp(d * 2.4, 0.0, 1.0);
}

// 太阳照到这里之前被云挡掉多少（1 没挡）。只看光线穿过云层中间那一点
float cel_cloud_shade(vec3 rel, float eyeY) {
    if (Cloud.w < 0.5 || LightDir.y < 0.05) return 1.0;
    float y = Cloud.x + Cloud.y * 0.3, up = y - eyeY - rel.y;
    if (up <= 0.0) return 1.0;
    vec3 p = rel + LightDir.xyz / LightDir.y * up;
    return 1.0 - 0.72 * smoothstep(0.02, 0.45, cel_cloud_density(vec3(p.x, y, p.z), false));
}
#endif
