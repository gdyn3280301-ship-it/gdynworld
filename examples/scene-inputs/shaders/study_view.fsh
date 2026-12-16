#version 150
uniform sampler2D SceneSampler;
uniform sampler2D ViewSampler;
uniform sampler2D ViewDepth;
uniform vec2 TargetSize;
in float strength;
out vec4 fragColor;

void main() {
    vec2 uv=gl_FragCoord.xy/TargetSize;
    fragColor=texture(SceneSampler,uv);
    vec2 local=(gl_FragCoord.xy-TargetSize*vec2(.965,.965))/(.31*min(TargetSize.x,TargetSize.y))+1.0;
    if (any(lessThan(local,vec2(0.0))) || any(greaterThan(local,vec2(1.0)))) return;
    float depth=textureLod(ViewDepth,local,0.0).r;
    float nearMask=1.0-smoothstep(.98,1.0,depth);
    vec3 c=textureLod(ViewSampler,local,0.0).rgb;
    float border=min(min(local.x,local.y),min(1.0-local.x,1.0-local.y));
    vec3 image=mix(vec3(.45,.92,1.0),c+vec3(.03,.2,.18)*nearMask,step(.008,border));
    fragColor.rgb=mix(fragColor.rgb,image,strength);
}
