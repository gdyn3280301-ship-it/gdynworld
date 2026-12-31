#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;
in vec4 iCol0, iCol1, iCol2, iCol3, iPositionLight, iTint;
uniform mat4 ViewProjection;
uniform vec3 Origin;
uniform sampler2D Lightmap;
uniform float uTime;
out vec4 tint;
out vec2 uv;
out float depth;
void main() {
    vec3 localPos=Position;
    mat4 model = mat4(iCol0,iCol1,iCol2,iCol3);
    vec4 p = model * vec4(localPos,1.0);
    p.xyz += (Origin+iPositionLight.xyz)*p.w;
    gl_Position = ViewProjection*p;
    depth = length(p.xyz);
    int light = int(iPositionLight.w);
    tint = Color*iTint*texelFetch(Lightmap,ivec2(light&15,light>>4),0);
    uv = UV0;
}
