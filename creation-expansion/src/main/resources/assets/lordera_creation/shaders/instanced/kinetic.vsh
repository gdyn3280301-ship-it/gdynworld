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

in vec4 aData0;
void main() {
    float angle = aData0.y*uTime + aData0.z;
    float c=cos(angle), s=sin(angle);
    vec3 v=Position-vec3(0.5);
    vec3 localPos=vec3(c*v.x+s*v.z,v.y,c*v.z-s*v.x);
    int axis=int(aData0.x);
    if (axis==1) localPos=vec3(localPos.y,-localPos.x,localPos.z);
    if (axis==2) localPos=vec3(localPos.x,-localPos.z,localPos.y);
    if (axis==3) localPos=vec3(localPos.x,-localPos.y,-localPos.z);
    if (axis==4) localPos=vec3(localPos.x,localPos.z,-localPos.y);
    if (axis==5) localPos=vec3(-localPos.y,localPos.x,localPos.z);

    mat4 model = mat4(iCol0,iCol1,iCol2,iCol3);
    vec4 p = model * vec4(localPos,1.0);
    p.xyz += (Origin+iPositionLight.xyz)*p.w;
    gl_Position = ViewProjection*p;
    depth = length(p.xyz);
    int light = int(iPositionLight.w);
    tint = Color*iTint*texelFetch(Lightmap,ivec2(light&15,light>>4),0);
    vec3 n=vec3(c*Normal.x+s*Normal.z,Normal.y,c*Normal.z-s*Normal.x);
    if (axis==1) n=vec3(n.y,-n.x,n.z);
    if (axis==2) n=vec3(n.x,-n.z,n.y);
    if (axis==3) n=vec3(n.x,-n.y,-n.z);
    if (axis==4) n=vec3(n.x,n.z,-n.y);
    if (axis==5) n=vec3(-n.y,n.x,n.z);
    tint.rgb *= 0.8 + 0.2*n.y - 0.15*n.x*n.x;
    uv = UV0;
}
