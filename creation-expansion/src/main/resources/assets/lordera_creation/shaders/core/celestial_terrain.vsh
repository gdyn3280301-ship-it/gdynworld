#version 330
#moj_import <light.glsl>
#moj_import <fog.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;
layout(location = 5) in uint MaterialId;

uniform sampler2D Sampler2;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 ChunkOffset;
uniform int FogShape;
uniform float GrassId;
uniform float LeavesId;
uniform float AquaticId;
uniform float HangingId;
uniform float FoliageStrength;
uniform float WindStrength;
uniform float Clock;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;
out vec3 normal;
out vec2 light;
out vec3 viewPos;
flat out uint material;

void main() {
    vec3 pos = Position + ChunkOffset;
    if (FoliageStrength > 0.01) {
        int corner = gl_VertexID & 3;
        vec3 world = floor(Position);
        float phase = dot(world, vec3(0.65, 0.25, 1.15));
        float wind = max(WindStrength, 0.0);
        float storm = max(wind - 1.0, 0.0);

        // 草、花、蕨与农作物：仅摆动顶部顶点，双频阵风随 WindStrength 动态增强
        if (GrassId > 0.5 && MaterialId == uint(GrassId) && (corner == 0 || corner == 3)) {
            float gust = (0.75 + 0.25 * sin(Clock * 0.75 + phase * 0.35)) * wind;
            float dx = sin(Clock * 2.2 + phase) * 0.14
                     + sin(Clock * 3.9 + phase * 1.7) * 0.04
                     + sin(Clock * 5.6 + phase * 2.3) * 0.03 * storm;
            float dz = cos(Clock * 1.85 + phase) * 0.11
                     + cos(Clock * 4.4 + phase * 1.9) * 0.028 * storm;
            pos.x += dx * gust * FoliageStrength;
            pos.z += dz * gust * FoliageStrength;
        }
        // 树叶与藤蔓：3D 明显而柔和的自然微风摇曳，随 WindStrength 增强
        if (LeavesId > 0.5 && MaterialId == uint(LeavesId)) {
            float sway = (sin(Clock * 1.8 + phase) * 0.072 + sin(Clock * 4.0 + phase * 1.6) * 0.022 * storm) * wind * FoliageStrength;
            float lift = (cos(Clock * 1.45 + phase * 1.2) * 0.036 + cos(Clock * 3.2 + phase * 1.4) * 0.012 * storm) * wind * FoliageStrength;
            float drift = (cos(Clock * 1.55 + phase * 0.85) * 0.055 + sin(Clock * 3.6 + phase * 1.3) * 0.018 * storm) * wind * FoliageStrength;
            pos.x += sway;
            pos.y += lift;
            pos.z += drift;
        }
        // 海草与海带：缓慢舒缓的水下暗流摆动
        if (AquaticId > 0.5 && MaterialId == uint(AquaticId)) {
            float aquaPhase = dot(Position, vec3(0.55, 0.75, 0.65));
            pos.x += (sin(Clock * 1.15 + aquaPhase) * 0.08 + sin(Clock * 1.95 + aquaPhase * 1.4) * 0.025) * FoliageStrength;
            pos.z += (cos(Clock * 0.95 + aquaPhase * 0.9) * 0.068) * FoliageStrength;
        }
        // 灯笼、垂根与锁链：底部顶点轻微钟摆晃动
        if (HangingId > 0.5 && MaterialId == uint(HangingId) && (corner == 1 || corner == 2)) {
            float swingX = (sin(Clock * 1.55 + phase) * 0.058 + sin(Clock * 3.3 + phase * 1.5) * 0.018 * storm) * wind * FoliageStrength;
            float swingZ = (cos(Clock * 1.25 + phase * 1.1) * 0.042 + cos(Clock * 2.9 + phase * 1.3) * 0.014 * storm) * wind * FoliageStrength;
            pos.x += swingX;
            pos.z += swingZ;
        }
    }
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    vertexDistance = fog_distance(pos, FogShape);
    // 直接输出纯净顶点色（生物群系着色 + 原版方块面 AO），不再乘原版光图，光照交由 celestial_lighting.fsh 在线性空间统一计算
    vertexColor = Color;
    texCoord0 = UV0;
    viewPos = pos;
    normal = Normal;
    light = vec2(UV2) / 240.0;
    material = MaterialId;
}
