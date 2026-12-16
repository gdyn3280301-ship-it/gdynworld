#version 150
uniform sampler2D DepthSampler;
uniform vec2 TargetSize;
in float strength;
out vec4 fragColor;
#moj_import "temporal_common.glsl"
void main() {
    ivec2 size=textureSize(DepthSampler,0);
    ivec2 p=clamp(ivec2(gl_FragCoord.xy / TargetSize * vec2(size)),ivec2(0),size-1);
    vec2 uv=(vec2(p)+0.5)/vec2(size);
    vec3 old;
    bool valid=previousSurface(uv,texelFetch(DepthSampler,p,0).r,old);
    fragColor=vec4(valid ? uv-old.xy : vec2(2.0),0.0,strength);
}
