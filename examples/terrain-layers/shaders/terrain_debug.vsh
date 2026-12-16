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
    // 交叉模型每个面的第 0、3 个顶点在上方：只动草尖，按世界坐标错开相位
    int corner = gl_VertexID & 3;
    if (GrassId > 0.5 && MaterialId == uint(GrassId) && (corner == 0 || corner == 3)) {
        vec3 world = floor(Position);
        float phase = dot(world, vec3(0.7, 0.0, 1.3));
        pos.x += sin(Clock * 2.1 + phase) * 0.12;
        pos.z += cos(Clock * 1.7 + phase) * 0.08;
    }
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    vertexDistance = fog_distance(pos, FogShape);
    vertexColor = Color * minecraft_sample_lightmap(Sampler2, UV2);
    texCoord0 = UV0;
    viewPos = pos;
    normal = Normal;
    light = vec2(UV2) / 240.0;
    material = MaterialId;
}
