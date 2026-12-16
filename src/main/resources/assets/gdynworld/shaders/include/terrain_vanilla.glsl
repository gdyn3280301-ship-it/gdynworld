// 和原版区块着色器一样的颜色计算，给只想改一部分（比如只改水、其余照原版）的地形通道用：按 MaterialId 分支，其余调这里。
// 顶点着色器照原版写：vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2)（要导入原版 light.glsl）；
// vertexDistance = fog_distance(pos, FogShape)（原版 fog.glsl）。
#ifndef GDYN_TERRAIN_VANILLA
#define GDYN_TERRAIN_VANILLA

#moj_import <fog.glsl>

// 片元：原版的贴图 × 顶点色 × ColorModulator，再上线性雾。cutoff：半透明 / 实心层 0，镂空层 0.1，镂空带 mipmap 层 0.5。
vec4 terrain_vanilla(sampler2D atlas, vec2 uv, vec4 vertexColor, vec4 modulator, float cutoff,
                     float vertexDistance, float fogStart, float fogEnd, vec4 fogColor) {
    vec4 color = texture(atlas, uv) * vertexColor * modulator;
    if (color.a < cutoff) discard;
    return linear_fog(color, vertexDistance, fogStart, fogEnd, fogColor);
}

#endif
