#version 150
#moj_import "surface_filter.glsl"
uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform vec4 Params;
uniform float MixMode;
in float strength;
out vec4 fragColor;

void main() {
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    vec4 src=texelFetch(SceneSampler,pixel,0);
    fragColor=src;
    if(!selectedMaterial(pixel,texelFetch(DepthSampler,pixel,0).r)) return;
    vec3 target=Params.rgb;
    if(MixMode>1.5) target*=src.rgb;
    else if(MixMode>0.5) target+=src.rgb;
    fragColor.rgb=mix(src.rgb,target,clamp(Params.a*strength,0.0,1.0));
}
