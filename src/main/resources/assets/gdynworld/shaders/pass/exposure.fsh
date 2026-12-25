#version 150
uniform sampler2D scene, exposure;
uniform float adaptation;
uniform int measure;
out vec4 result;
void main() {
    if(measure==2) { result=texelFetch(scene,ivec2(gl_FragCoord.xy),0); return; }
    if(measure!=0) {
        float logY=0.0;
        for(int y=0;y<8;y++) for(int x=0;x<12;x++) {
            vec2 uv=(vec2(x,y)+0.5)/vec2(12,8);
            vec3 c=max(vec3(0),textureLod(scene,uv,0.0).rgb);
            float l=dot(c*c,vec3(0.2126,0.7152,0.0722));
            logY+=log2(clamp(l,0.006,4.0));
        }
        float gain=clamp(exp2((-2.7-logY/96.0)*0.27),0.72,1.55);
        result=vec4(gain,0,0,adaptation);
        return;
    }
    vec4 src=texelFetch(scene,ivec2(gl_FragCoord.xy),0);
    vec3 c=max(src.rgb,vec3(0))*texelFetch(exposure,ivec2(0),0).r;
    float peak=max(c.r,max(c.g,c.b));
    if(peak>0.76) c*=(1.0-0.24*exp((0.76-peak)/0.24))/peak;
    result=vec4(c,src.a);
}
