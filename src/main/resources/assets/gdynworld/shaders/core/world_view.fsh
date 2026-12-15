#version 150
in vec2 uv;
in vec4 tint;
uniform sampler2D ViewSampler;
out vec4 fragColor;
void main(){
    fragColor=texture(ViewSampler,uv)*tint;
}
