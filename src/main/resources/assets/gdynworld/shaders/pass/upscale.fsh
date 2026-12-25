#version 150
// 放大：Catmull-Rom 五次采样，结果夹在附近几个像素的范围里（不出光边），再按反差锐化一点
uniform sampler2D scene;
in vec2 uv;
out vec4 result;
void main() {
    vec2 size=vec2(textureSize(scene,0)),p=uv*size,c=floor(p-0.5)+0.5,f=p-c;
    vec2 w0=f*(-0.5+f*(1.0-0.5*f)),w1=1.0+f*f*(-2.5+1.5*f),w2=f*(0.5+f*(2.0-1.5*f)),w3=f*f*(-0.5+0.5*f),m=w1+w2;
    vec2 a=(c-1.0)/size,b=(c+w2/m)/size,d=(c+2.0)/size;
    vec4 s=vec4(textureLod(scene,vec2(b.x,a.y),0.0).rgb,1)*(m.x*w0.y)+vec4(textureLod(scene,vec2(a.x,b.y),0.0).rgb,1)*(w0.x*m.y)
          +vec4(textureLod(scene,b,0.0).rgb,1)*(m.x*m.y)+vec4(textureLod(scene,vec2(d.x,b.y),0.0).rgb,1)*(w3.x*m.y)
          +vec4(textureLod(scene,vec2(b.x,d.y),0.0).rgb,1)*(m.x*w3.y);
    vec3 color=s.rgb/s.a,lo=vec3(9),hi=vec3(0),sum=vec3(0);
    ivec2 at=ivec2(floor(p-0.5)),most=ivec2(size)-1;
    for(int y=0;y<2;y++) for(int x=0;x<2;x++) {
        vec3 t=texelFetch(scene,clamp(at+ivec2(x,y),ivec2(0),most),0).rgb;
        lo=min(lo,t); hi=max(hi,t);
    }
    vec2 e=0.9/size;
    sum=textureLod(scene,uv+vec2(e.x,0),0.0).rgb+textureLod(scene,uv-vec2(e.x,0),0.0).rgb+textureLod(scene,uv+vec2(0,e.y),0.0).rgb+textureLod(scene,uv-vec2(0,e.y),0.0).rgb;
    vec3 span=hi-lo,sharp=clamp(color,lo,hi)*1.0;
    float room=1.0-clamp(max(span.r,max(span.g,span.b))*1.5,0.0,0.7);   // 反差已经大的地方少锐化
    result=vec4(clamp(sharp+(sharp-sum*0.25)*0.55*room,0.0,1.0),1);
}
