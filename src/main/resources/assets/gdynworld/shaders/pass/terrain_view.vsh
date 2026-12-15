#version 150
in vec3 Position;
in vec4 Color;
in vec2 UV0;
uniform mat4 transform;
uniform vec3 offset;
out vec2 uv;
out vec4 tint;
void main() {
    gl_Position=transform*vec4(Position+offset,1);
    uv=UV0;
    tint=Color;
}
