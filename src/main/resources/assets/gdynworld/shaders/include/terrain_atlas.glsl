// 地形通道的图集工具（TerrainLayers.Builder.atlasRects()）。原版 BLOCK 格式没有切线，切线基用屏幕导数求。
#ifndef GDYN_TERRAIN_ATLAS
#define GDYN_TERRAIN_ATLAS

// 图集 UV 所在贴图的矩形 (u0, v0, u1, v1)。
vec4 terrain_sprite_rect(sampler2D rects, vec2 uv) {
    vec2 grid = vec2(textureSize(rects, 0));
    return texelFetch(rects, ivec2(clamp(uv * grid, vec2(0.0), grid - 1.0)), 0);
}

// 贴图内 0～1 的局部 UV（动画贴图每帧相同）。矩形为零（没取到）时原样返回。
vec2 terrain_local_uv(vec4 rect, vec2 uv) {
    vec2 size = rect.zw - rect.xy;
    return any(lessThanEqual(size, vec2(0.0))) ? uv : (uv - rect.xy) / size;
}

// 局部 UV 换回图集 UV（视差、平铺偏移后用）；fract 让偏移在贴图内循环。
vec2 terrain_atlas_uv(vec4 rect, vec2 local) {
    return rect.xy + fract(local) * (rect.zw - rect.xy);
}

// 世界（相机相对）位置 + 法线 + 图集 UV → TBN（列：切线、副切线、法线）。片元着色器用。
mat3 terrain_tbn(vec3 pos, vec3 normal, vec2 uv) {
    vec3 dp1 = dFdx(pos), dp2 = dFdy(pos);
    vec2 du1 = dFdx(uv), du2 = dFdy(uv);
    vec3 n = normalize(normal);
    vec3 r1 = cross(dp2, n), r2 = cross(n, dp1);
    vec3 t = r1 * du1.x + r2 * du2.x;
    vec3 b = r1 * du1.y + r2 * du2.y;
    float scale = inversesqrt(max(max(dot(t, t), dot(b, b)), 1e-20));
    return mat3(t * scale, b * scale, n);
}

// LabPBR 法线图（RG = 切线空间 XY）解码。
vec3 terrain_labpbr_normal(vec4 texel) {
    vec2 xy = texel.rg * 2.0 - 1.0;
    return vec3(xy, sqrt(max(0.0, 1.0 - dot(xy, xy))));
}

#endif
