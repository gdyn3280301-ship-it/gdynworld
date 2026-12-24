#version 330
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;
in vec3 Normal;
layout(location = 5) in uint MaterialId;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 BodyMat;
uniform vec3 ChunkOffset;
uniform float Flat;
out vec4 tint;
out vec2 texCoord0;
out vec2 light;
out vec3 rel;
flat out uint material;

void main() {
    vec4 at = BodyMat * vec4(Position + ChunkOffset, 1.0);
    rel = at.xyz;
    gl_Position = ProjMat * ModelViewMat * at;
    vec3 a = abs(Normal);
    float face = a.y > 0.5 ? (Flat > 0.5 ? 0.9 : Normal.y > 0.0 ? 1.0 : 0.5) : a.z > a.x ? 0.8 : 0.6;
    tint = vec4(min(Color.rgb / face, 1.0), Color.a);
    texCoord0 = UV0;
    light = clamp(vec2(UV2) / 240.0, 0.0, 1.0);
    material = MaterialId;
}
