#version 150
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 Center;
uniform float EffectRadius;
out vec4 vertexColor;

void main() {
    // Conservative projected bounds, including cameras inside the effect volume.
    vec2 lo=vec2(1), hi=vec2(-1);
    for(int i=0;i<8;i++){
        vec3 corner=vec3(i&1,(i>>1)&1,(i>>2)&1)*2.0-1.0;
        vec4 clip=ProjMat*ModelViewMat*vec4(Center+corner*EffectRadius,1);
        if(clip.w<=0.0){ lo=vec2(-1); hi=vec2(1); break; }
        lo=min(lo,clip.xy/clip.w);
        hi=max(hi,clip.xy/clip.w);
    }
    gl_Position=vec4(mix(max(lo,vec2(-1)),min(hi,vec2(1)),UV0),-1,1);
    vertexColor=Color;
}
