#version 330
#moj_import <fog.glsl>
#moj_import <gdynworld:terrain_atlas.glsl>

uniform sampler2D Sampler0;
uniform sampler2D NormalAtlas;
uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform float GrassId;
uniform float LeavesId;
uniform float AquaticId;
uniform float EmissiveId;
uniform float ViewPass;

in float vertexDistance;
in vec4 vertexColor;
in vec2 texCoord0;
in vec3 normal;
in vec2 light;
in vec3 viewPos;
flat in uint material;

layout(location = 0) out vec4 fragColor;
layout(location = 1) out vec4 normalOut;
layout(location = 2) out vec4 lightOut;

void main() {
    // 阴影副视图（ViewPass > 0.5）：火把、灯笼、萤石等自发光光源绝不投射阴影
    if (ViewPass > 0.5 && EmissiveId > 0.5 && material == uint(EmissiveId)) discard;
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.1) discard;

    bool isEmissive = EmissiveId > 0.5 && material == uint(EmissiveId);
    bool isFoliage = (GrassId > 0.5 && material == uint(GrassId))
                  || (LeavesId > 0.5 && material == uint(LeavesId))
                  || (AquaticId > 0.5 && material == uint(AquaticId));
    float tag = isEmissive ? 1.0 : (isFoliage ? 0.5 : 0.0);

    // 直接输出纯净 sRGB 反照率；自发光与远景雾分别交由 celestial_lighting.fsh / celestial_post.fsh 在线性空间统一计算
    fragColor = color;

    vec3 n = terrain_tbn(viewPos, normal, texCoord0) * terrain_labpbr_normal(texture(NormalAtlas, texCoord0));
    // A 通道存真实地形视距 length(viewPos)（RGBA16F 浮点），供后处理精确区分地形与前景实体，杜绝实体被背后地面反射穿透变半透明
    normalOut = vec4(normalize(n) * 0.5 + 0.5, max(length(viewPos), 0.05));
    // R = 方块光，G = 天空光，B = 材质标记（0.0 普通，0.5 植被 SSS，1.0 自发光），A = 地形写入标志
    lightOut = vec4(clamp(light, 0.0, 1.0), tag, 1.0);
}
