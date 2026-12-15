#version 150
#moj_import <light.glsl>
#moj_import <fog.glsl>

in vec3 Position;
in vec3 Normal;
in vec2 UV0;
in vec4 Joints;
in vec4 Weights;

layout(std140) uniform Bones {
    mat4 palette[256];
};
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat4 Pose;
uniform mat3 PoseNormal;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;
uniform int FogShape;
uniform sampler2D Sampler2;
uniform ivec2 PackedLight;

out float distanceToCamera;
out vec2 uv;
out vec3 illumination;
out vec3 pos;
out vec3 normal;
out vec3 lightmap;

void main() {
    ivec4 j = ivec4(Joints);
    mat4 skin = palette[j.x] * Weights.x + palette[j.y] * Weights.y
              + palette[j.z] * Weights.z + palette[j.w] * Weights.w;
    vec4 p = Pose * skin * vec4(Position, 1.0);
    gl_Position = ProjMat * ModelViewMat * p;
    distanceToCamera = fog_distance(p.xyz, FogShape);
    uv = UV0;
    mat3 m = mat3(skin);
    vec3 n = abs(determinant(m)) > 0.0000001 ? transpose(inverse(m)) * Normal : Normal;
    n = PoseNormal * n;
    n = dot(n,n) > 0.0000001 ? normalize(n) : vec3(0.0,1.0,0.0);
    pos = p.xyz;
    normal = n;
    lightmap = texelFetch(Sampler2, PackedLight / 16, 0).rgb;
    illumination = minecraft_mix_light(Light0_Direction, Light1_Direction, n, vec4(1.0)).rgb * lightmap;
}
