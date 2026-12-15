#version 150
#moj_import <gdynworld:effect_depth.glsl>
uniform vec4 Params;
in vec4 vertexColor;
out vec4 fragColor;
in vec2 uv;
void main() {
    float z=sceneDepth();
    float gap=z>=1.0?1e4:viewPosition(gl_FragCoord.z).z-viewPosition(z).z;
    float fade=smoothstep(0.0,Params.x>0.0?Params.x:0.4,gap);
    vec2 p=uv*2.0-1.0;
    float density=max(0.0,1.0-dot(p,p));
    fragColor=vec4(vertexColor.rgb,vertexColor.a*density*density*fade*lifetime());
}
