#version 150

in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Progress;
uniform vec4 Params;
out vec2 uv;

void main() {
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 root = Position - vec3(corner.x * 25.0, 0.02, corner.y * 25.0);
    float t = clamp(Progress, 0.0, 1.0);
    float travel = t * t * (3.0 - 2.0 * t);
    vec3 at = root + Params.xyz * travel + vec3(0.0, 0.48 + 1.18 * sin(t * 3.14159265), 0.0);
    vec4 point = ModelViewMat * vec4(at, 1.0);
    vec2 projected = (mat3(ModelViewMat) * Params.xyz).xy;
    vec2 forward = length(projected) > 0.01 ? normalize(projected) : vec2(1.0, 0.0);
    vec2 across = vec2(-forward.y, forward.x);
    point.xy += forward * corner.x * 1.43 + across * corner.y * 0.65;
    gl_Position = ProjMat * point;
    uv = UV0;
}
