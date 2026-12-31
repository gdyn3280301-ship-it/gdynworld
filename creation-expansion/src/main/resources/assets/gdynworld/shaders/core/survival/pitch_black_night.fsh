#version 150

// GTNH 同款纯黑夜晚后处理（邻域平滑包络 + 暖光识别，消除草地/深色纹理像素噪点）：
// Params.x = 全黑强度(0..1), Params.y = 保留星光(0..1), Params.z = 最低环境底光(0..0.06)
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform vec4 Params;
out vec4 fragColor;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    ivec2 sz = textureSize(SceneSampler, 0) - ivec2(1);
    vec3 col = texelFetch(SceneSampler, px, 0).rgb;
    float strength = clamp(Params.x, 0.0, 1.0);
    if (strength <= 0.001) {
        fragColor = vec4(col, 1.0);
        return;
    }

    float lum = luma(col);
    float z = texelFetch(DepthSampler, px, 0).r;
    if (z >= 0.9999) {
        float starMask = smoothstep(0.22, 0.62, lum) * clamp(Params.y, 0.0, 1.0);
        vec3 darkSky = col * max(starMask, Params.z);
        fragColor = vec4(mix(col, darkSky, strength), 1.0);
        return;
    }

    // 采 8 邻域平滑光场包络（避免草方块明暗像素被单点阈值切碎成噪点）
    // 同时叠加暖色方块光特征（原版夜空偏冷蓝 b>=r，人工光源偏暖黄 r>b）
    float envSum = lum;
    float envMax = lum;
    float warmSum = max(0.0, col.r - col.b);
    const int R1 = 6;
    const int R2 = 14;
    ivec2 offs[8] = ivec2[8](
        ivec2( R1,  0), ivec2(-R1,  0), ivec2( 0,  R1), ivec2( 0, -R1),
        ivec2( R2, R2), ivec2(-R2, R2), ivec2( R2,-R2), ivec2(-R2,-R2)
    );
    for (int i = 0; i < 8; i++) {
        ivec2 sp = clamp(px + offs[i], ivec2(0), sz);
        float szDepth = texelFetch(DepthSampler, sp, 0).r;
        // 不把天空像素混进地形光场
        if (szDepth >= 0.9999) continue;
        vec3 sc = texelFetch(SceneSampler, sp, 0).rgb;
        float sl = luma(sc);
        envSum += sl;
        envMax = max(envMax, sl);
        warmSum += max(0.0, sc.r - sc.b);
    }
    float envAvg = envSum / 9.0;
    float warm = warmSum / 9.0;

    // 用平滑平均 + 局部包络 + 暖光增益决定照明遮罩：同一块草皮不会明暗撕裂
    float signal = envAvg * 0.55 + envMax * 0.45 + warm * 0.55;
    float litMask = smoothstep(0.18, 0.44, signal);
    // 软化中暗部衰减曲线，让光圈边缘过渡自然柔和
    litMask = litMask * litMask * (3.0 - 2.0 * litMask);

    float feetGlow = (1.0 - smoothstep(0.88, 0.96, z)) * 0.06;
    float keep = clamp(max(litMask, feetGlow), Params.z, 1.0);
    fragColor = vec4(mix(col, col * keep, strength), 1.0);
}
