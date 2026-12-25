// 库包示例：别的包写 #include <demo-lib>:common/ring.glsl 就能用。

// 从中心往外扩的环，边缘带一圈波纹。uv 是 0~1 的贴图坐标，返回 0~1 的亮度。
float shockRing(vec2 uv, float progress, float width) {
    vec2 p = uv * 2.0 - 1.0;
    float wave = sin(atan(p.y, p.x) * 12.0) * 0.02;
    float ring = 1.0 - smoothstep(0.0, width, abs(length(p) + wave - progress));
    return ring * (1.0 - progress);
}
