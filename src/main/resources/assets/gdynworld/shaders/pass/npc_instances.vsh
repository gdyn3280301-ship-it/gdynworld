#version 150
in vec4 Position;
in vec2 UV;
in vec3 Normal;
in vec4 BackPosition;
in vec2 BackUV;
in vec3 BackNormal;
layout(std140) uniform Palette { vec4 rows[1024]; };
uniform int Stride;
uniform int Proxy;
uniform mat4 ViewProj;
uniform vec3 Light0;
uniform vec3 Light1;
uniform sampler2D Lightmap;
uniform int FogShape;
out vec4 color;
out vec2 uv;
out float fogAt;

void main() {
    int base = gl_InstanceID * Stride;
    int bone = base + 3 * int(Position.w);
    vec4 x = rows[bone], y = rows[bone+1], z = rows[bone+2];
    mat3 linear = transpose(mat3(x.xyz, y.xyz, z.xyz));
    vec3 origin = vec3(x.w, y.w, z.w);
    vec3 a = linear[0], b = linear[1], c = linear[2];
    mat3 normals = mat3(cross(b,c), cross(c,a), cross(a,b));
    float flip = dot(a, normals[0]) < 0.0 ? -1.0 : 1.0;
    vec3 n = normalize(normals * Normal) * flip;
    vec3 at = origin + linear * Position.xyz;
    uv = UV;
    // Compare the transformed face plane with the eye at the camera-space origin.
    // Opposite faces retain independent vertex order and UVs, including mirrored arms.
    // Evaluate at a common point on the plane, so all six vertices make
    // the same choice even when the eye lies almost exactly in that plane.
    vec3 plane = origin + linear * (Normal * dot(Normal, Position.xyz));
    if (Proxy != 0 && dot(n, plane) > 0.0) {
        at = origin + linear * BackPosition.xyz;
        n = normalize(normals * BackNormal) * flip;
        uv = BackUV;
    }
    vec2 light = rows[base + Stride - 1].xy;
    float lit = min(1.0, (max(0.0, dot(Light0,n)) + max(0.0, dot(Light1,n))) * 0.6 + 0.4);
    color = vec4(vec3(lit), 1.0) * texelFetch(Lightmap, ivec2(light), 0);
    fogAt = FogShape == 0 ? length(at) : max(length(at.xz), abs(at.y));
    gl_Position = ViewProj * vec4(at, 1.0);
}
