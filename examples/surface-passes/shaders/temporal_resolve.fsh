#version 150
uniform sampler2D SceneSampler;
uniform sampler2D CurrentDepth;
uniform sampler2D PreviousColor;
uniform sampler2D PreviousDepth;
uniform float PreviousColorValid;
uniform float PreviousDepthValid;
uniform mat4 PrevInvProjMat;
uniform vec4 FrameInfo;
uniform vec4 Params;
in float strength;
out vec4 fragColor;
#moj_import "temporal_common.glsl"
vec3 toYCoCg(vec3 rgb) {
    return vec3(dot(rgb,vec3(.25,.5,.25)),(rgb.r-rgb.b)*.5,(-rgb.r+2.0*rgb.g-rgb.b)*.25);
}

vec3 fromYCoCg(vec3 c) {
    return vec3(c.x+c.y-c.z,c.x+c.z,c.x-c.y-c.z);
}

float previousDistance(vec2 uv,float z) {
    vec4 p=PrevInvProjMat*vec4(vec3(uv,z)*2.0-1.0,1.0);
    return abs(p.z)/max(abs(p.w),1e-7);
}

void main() {
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    ivec2 size=textureSize(SceneSampler,0);
    vec4 current=texelFetch(SceneSampler,pixel,0);
    fragColor=current;
    if (PreviousColorValid<.5 || PreviousDepthValid<.5 || FrameInfo.z>=3.0) return;
    vec2 uv=gl_FragCoord.xy/vec2(size);
    vec3 last;
    if (!previousSurface(uv,texelFetch(CurrentDepth,pixel,0).r,last)) return;
    vec2 motion=(uv-last.xy)*vec2(size);
    float speed=length(motion);
    if (speed>=96.0) return;
    ivec2 oldPixel=clamp(ivec2(last.xy*vec2(size)),ivec2(0),size-1);
    float saved=texelFetch(PreviousDepth,oldPixel,0).r;
    if (saved>=1.0) return;
    float predicted=previousDistance(last.xy,last.z);
    float error=abs(previousDistance(last.xy,saved)-predicted);
    float tolerance=.025+predicted*.012;
    if (error>=tolerance) return;

    vec3 center=toYCoCg(current.rgb);
    vec3 low=center, high=center;
    ivec2 axis=ivec2(1,0);
    for (int i=0;i<4;i++) {
        ivec2 q=clamp(pixel+axis,ivec2(0),size-1);
        vec3 sampleColor=toYCoCg(texelFetch(SceneSampler,q,0).rgb);
        low=min(low,sampleColor);
        high=max(high,sampleColor);
        axis=ivec2(-axis.y,axis.x);
    }
    vec3 history=toYCoCg(textureLod(PreviousColor,last.xy,0.0).rgb);
    vec3 limited=clamp(history,low,high);
    float rejection=length(history-limited)/(.04+max(center.x,0.0));
    float confidence=(1.0-smoothstep(.35,1.0,error/tolerance))/(1.0+speed*.055+rejection*4.0);
    float weight=pow(clamp(Params.x,0.0,.99),clamp(TemporalInfo.y*60.0,.25,4.0));
    fragColor.rgb=mix(current.rgb,fromYCoCg(limited),weight*confidence*strength);
}
