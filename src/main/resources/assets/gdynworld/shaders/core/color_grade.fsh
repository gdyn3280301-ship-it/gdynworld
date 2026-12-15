#version 150
uniform sampler2D SceneSampler;
uniform vec4 Params;
uniform float Progress;
in float strength;
out vec4 fragColor;

void main() {
    vec4 src=texelFetch(SceneSampler,ivec2(gl_FragCoord.xy),0);
    vec3 c=pow(src.rgb,vec3(2.2));
    c*=exp2(clamp(Params.x,-2.0,2.0));
    c*=vec3(1.0,1.0,1.0)+clamp(Params.y,-1.0,1.0)*vec3(0.32,0.0,-0.32);
    float luma=dot(c,vec3(0.2126,0.7152,0.0722));
    c=mix(vec3(luma),c,1.0+clamp(Params.z,-1.0,1.0));
    c=(c-0.18)*(1.0+clamp(Params.w,-1.0,1.0))+0.18;
    c=pow(clamp(c,0.0,1.0),vec3(1.0/2.2));
    fragColor=vec4(mix(src.rgb,c,strength*(1.0-smoothstep(0.8,1.0,Progress))),src.a);
}
