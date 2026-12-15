#version 150
uniform sampler2D source, emitter, scene;
uniform int mode;
in vec2 uv;
out vec4 result;
void main(){
    ivec2 size=textureSize(source,0);
    vec3 sum=vec3(0);
    if(mode==0){
        for(int i=0;i<4;i++){
            ivec2 p=min(ivec2(gl_FragCoord.xy)*2+ivec2(i&1,i>>1),size-1);
            if(texelFetch(emitter,p,0).r<=texelFetch(scene,p,0).r)
                sum+=texelFetch(source,p,0).rgb*0.25;
        }
    }else{
        vec2 d=(mode==1?vec2(1,0):vec2(0,1))/vec2(size);
        sum=texture(source,uv).rgb*0.2;
        for(int i=0;i<3;i++){
            vec2 offset=d*(1.5+2.0*i);
            sum+=(texture(source,uv+offset).rgb+texture(source,uv-offset).rgb)
                *(i==0?0.23:i==1?0.12:0.05);
        }
        if(mode==2) {
            sum*=0.72;
            float peak=max(sum.r,max(sum.g,sum.b));
            if(peak>0.25) sum*=(1.0-0.75*exp((0.25-peak)/0.75))/peak;
        }
    }
    result=vec4(sum,0);
}
