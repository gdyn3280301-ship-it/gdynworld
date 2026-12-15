#version 150
in vec2 UV0;
in vec4 Color;
out float strength;
void main() {
    gl_Position=vec4(UV0*2.0-1.0,0,1);
    strength=Color.a;
}
