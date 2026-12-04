#version 150

in vec3 Position;
in vec2 UV0;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float Time;
uniform vec4 Params;
out vec2 uv;
out float turn;

void main() {
    vec2 corner = UV0 * 2.0 - 1.0;
    vec3 root = Position - vec3(corner.x * 4.2, 0.02, corner.y * 4.2);
    float phase = Params.x;
    turn = phase + Time * 5.6;
    float radius = 2.25 + 0.25 * sin(Time * 2.3 + phase * 2.0);
    vec3 center = root + vec3(cos(turn) * radius, 0.86 + 0.27 * sin(turn * 2.0 + phase), sin(turn) * radius);
    vec4 view = ModelViewMat * vec4(center, 1.0);
    view.xy += corner * vec2(0.64);
    gl_Position = ProjMat * view;
    uv = UV0;
}
