#version 150

in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Time;
uniform vec4 Params;
out vec2 uv;
out float wave;

void main() {
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 root = Position - vec3(corner.x * 3.6, 0.02, corner.y * 3.6);
    float angle = Params.x + Time * 0.48;
    float radius = 1.45 + 0.15 * sin(Time * 2.5 + Params.x * 2.0);
    wave = sin(Time * 4.0 + Params.x * 2.2);
    vec3 center = root + vec3(cos(angle) * radius, 1.07 + 0.13 * wave, sin(angle) * radius);
    vec4 point = ModelViewMat * vec4(center, 1.0);
    point.xy += corner * vec2(0.67, 1.12);
    gl_Position = ProjMat * point;
    uv = UV0;
}
