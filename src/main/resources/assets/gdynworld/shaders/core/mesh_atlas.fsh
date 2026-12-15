#version 150
uniform sampler2D Atlas;
in vec4 vertexColor;
in vec2 uv;
out vec4 fragColor;
void main() { fragColor=vertexColor*texture(Atlas,uv); }
