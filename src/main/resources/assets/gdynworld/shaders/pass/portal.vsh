#version 150
in vec3 Position;
uniform mat4 clip;
uniform mat4 from;
out vec4 seen;
void main() {
    gl_Position = clip * vec4(Position, 1.0);
    seen = from * vec4(Position, 1.0);
}
