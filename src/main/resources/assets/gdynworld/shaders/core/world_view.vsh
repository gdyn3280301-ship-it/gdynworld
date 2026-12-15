#version 150
in vec2 UV0;
in vec4 Color;
uniform vec4 ViewRect;
out vec2 uv;
out vec4 tint;
void main(){
    uv=UV0;
    tint=Color;
    gl_Position=vec4((ViewRect.xy+uv*ViewRect.zw)*2.0-1.0,0,1);
}
