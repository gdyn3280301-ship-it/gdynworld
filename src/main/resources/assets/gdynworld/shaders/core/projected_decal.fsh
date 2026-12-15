#version 150
#moj_import <gdynworld:effect_depth.glsl>
uniform vec4 Params;
in vec4 vertexColor;
out vec4 fragColor;
uniform mat4 InvViewMat;
uniform vec3 Center;
uniform float EffectRadius;
uniform sampler2D Pattern;
void main() {
    float z=sceneDepth();
    vec3 p=(InvViewMat*vec4(viewPosition(z),1)).xyz-Center;
    vec3 n=cross(dFdx(p),dFdy(p));
    float facing=n.y*inversesqrt(max(dot(n,n),1e-24));
    float h=Params.x>0.0?min(Params.x,EffectRadius):EffectRadius;
    float c=cos(Params.y),s=sin(Params.y);
    vec2 uv=mat2(c,s,-s,c)*p.xz/max(EffectRadius,0.001)*0.5+0.5;
    vec4 ink=texture(Pattern,uv)*vertexColor;
    if(z>=1.0 || abs(p.y)>h || any(greaterThan(abs(uv-0.5),vec2(0.5)))) discard;
    fragColor=vec4(ink.rgb,ink.a*smoothstep(0.1,0.5,facing)*lifetime());
}
