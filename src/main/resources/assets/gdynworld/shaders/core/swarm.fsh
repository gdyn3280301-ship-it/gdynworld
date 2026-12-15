#version 150
in vec2 offset;
in vec4 tint;
out vec4 fragColor;
void main() {
    float density=max(0.0,1.0-dot(offset,offset));
    fragColor=vec4(tint.rgb,tint.a*density*density);
}
