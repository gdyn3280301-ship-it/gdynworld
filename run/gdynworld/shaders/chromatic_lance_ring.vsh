#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Progress;
uniform vec4 Params;
out vec2 uv;
out vec4 vertexColor;

void main() {
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 center = Position - vec3(corner.x * 3.70, 0.02, corner.y * 3.70);
    vec3 axis = normalize(Params.xyz);
    vec3 base = abs(axis.y) < 0.91 ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
    vec3 right = normalize(cross(axis, base));
    vec3 up = cross(right, axis);
    float opening = smoothstep(Params.w * 0.18, Params.w * 0.18 + 0.34, Progress);
    vec3 world = center + (right * corner.x + up * corner.y) * mix(0.32, 4.15, opening) + axis * Progress * 0.48;
    gl_Position = ProjMat * ModelViewMat * vec4(world, 1.0);
    uv = UV0;
    vertexColor = Color;
}
