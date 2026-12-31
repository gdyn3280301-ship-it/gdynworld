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
uniform sampler2D Sampler6;
uniform int BoneBase;

mat4 bakedJoint(int joint, int row) {
    int x = 4 * (BoneBase - 1 + joint);
    return mat4(texelFetch(Sampler6, ivec2(x, row), 0),
                texelFetch(Sampler6, ivec2(x+1, row), 0),
                texelFetch(Sampler6, ivec2(x+2, row), 0),
                texelFetch(Sampler6, ivec2(x+3, row), 0));
}
uniform ivec2 PackedLight;

// Up to eight dents in file space, rest pose: columns are centre+radius and direction*depth. See GlbDents.
uniform int DentCount;
uniform mat4 Dents0;
uniform mat4 Dents1;
uniform mat4 Dents2;
uniform mat4 Dents3;
uniform mat4 DentSpace;

void carve(mat4 pair, int i, vec3 at, inout vec3 move, inout vec3 n) {
    vec4 c = pair[i * 2];
    vec3 push = pair[i * 2 + 1].xyz;
    if (c.w <= 0.0) return;
    vec3 d = at - c.xyz;
    // Fades faster along the push, so the far side of a thin shell stays put. Same as GlbDents.BEHIND.
    vec3 dir = push / max(1e-6, length(push));
    float behind = 1.8 * max(0.0, dot(d, dir));
    float f = 1.0 - (dot(d, d) + behind * dot(d, dir)) / (c.w * c.w);
    if (f <= 0.0) return;
    move += push * f * f;
    vec3 slope = (d + behind * dir) * (-4.0 * f / (c.w * c.w));
    n -= slope * (dot(n, push) / max(0.2, 1.0 + dot(slope, push)));
}

void dent(inout vec3 p, inout vec3 n) {
    mat3 space = mat3(DentSpace);
    vec3 at = (DentSpace * vec4(p, 1.0)).xyz;
    vec3 move = vec3(0.0);
    vec3 m = normalize(transpose(inverse(space)) * n);
    // Same order as GlbDents: overlapping dents bend the normal one after another.
    for (int i = 0; i < 2; i++) carve(Dents0, i, at, move, m);
    if (DentCount > 2) for (int i = 0; i < 2; i++) carve(Dents1, i, at, move, m);
    if (DentCount > 4) for (int i = 0; i < 2; i++) carve(Dents2, i, at, move, m);
    if (DentCount > 6) for (int i = 0; i < 2; i++) carve(Dents3, i, at, move, m);
    if (move == vec3(0.0)) return;
    p += inverse(space) * move;
    n = normalize(transpose(space) * m);
}

out float distanceToCamera;
out vec2 uv;
out vec3 illumination;
out vec3 pos;
out vec3 normal;
out vec3 lightmap;

void main() {
    ivec4 j = ivec4(Joints);
    mat4 skin;
    if (BoneBase > 0) {
        mat4 root = palette[gl_InstanceID];
        int row = int(root[0].w);
        root[0].w = 0.0;
        mat4 localPose = bakedJoint(j.x, row) * Weights.x;
        if (Weights.y > 0.0) localPose += bakedJoint(j.y, row) * Weights.y;
        if (Weights.z > 0.0) localPose += bakedJoint(j.z, row) * Weights.z;
        if (Weights.w > 0.0) localPose += bakedJoint(j.w, row) * Weights.w;
        skin = root * localPose;
    } else {
        // Ordinary draws have instance ID zero. Rigid batches use joint zero with unit weight.
        skin = palette[j.x + gl_InstanceID] * Weights.x + palette[j.y] * Weights.y
             + palette[j.z] * Weights.z + palette[j.w] * Weights.w;
    }
    vec3 at = Position;
    vec3 facing = Normal;
    if (DentCount > 0) dent(at, facing);
    vec4 p = Pose * skin * vec4(at, 1.0);
    gl_Position = ProjMat * ModelViewMat * p;
    distanceToCamera = fog_distance(p.xyz, FogShape);
    uv = UV0;
    mat3 m = mat3(skin);
    vec3 n = abs(determinant(m)) > 0.0000001 ? transpose(inverse(m)) * facing : facing;
    n = PoseNormal * n;
    n = dot(n,n) > 0.0000001 ? normalize(n) : vec3(0.0,1.0,0.0);
    pos = p.xyz;
    normal = n;
    lightmap = texelFetch(Sampler2, PackedLight / 16, 0).rgb;
    illumination = minecraft_mix_light(Light0_Direction, Light1_Direction, n, vec4(1.0)).rgb * lightmap;
}
