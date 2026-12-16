#version 150
uniform sampler2D DepthSampler;
in float strength;
out vec4 fragColor;
#define HIZ_INPUT DepthSampler
#define HIZ_PAIR rr
#moj_import "hiz_common.glsl"
void main() {
    fragColor=vec4(depthBounds(ivec2(gl_FragCoord.xy)*2),0.0,strength);
}
