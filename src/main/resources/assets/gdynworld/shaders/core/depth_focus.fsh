#version 150
#moj_import <gdynworld:effect_depth.glsl>
uniform sampler2D SceneSampler;
uniform vec4 Params;
uniform int TapCount;
in float strength;
out vec4 fragColor;

float distanceAt(ivec2 pixel) {
    float z=texelFetch(DepthSampler,pixel,0).r;
    if(z>=1.0) return 100000.0;
    return max(0.01,-viewPosition(vec2(pixel)+0.5,z).z);
}

void main() {
    ivec2 size=textureSize(SceneSampler,0);
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    vec4 src=texelFetch(SceneSampler,pixel,0);
    float z=distanceAt(pixel);
    float target=Params.x>0.0?Params.x:distanceAt(size/2);
    float band=Params.y>0.0?Params.y:1.0;
    float blur=clamp((abs(z-target)-band)/max(z,0.1),0.0,1.0);
    float maxRadius=TapCount<=4?3.0:8.0;
    float radius=blur*(Params.z>0.0?min(Params.z,maxRadius):min(5.0,maxRadius));
    if(radius<0.5){ fragColor=src; return; }
    vec3 sum=src.rgb;
    float weight=1.0;
    for(int i=0;i<TapCount;i++){
        float angle=float(i)*2.39996323;
        vec2 delta=vec2(cos(angle),sin(angle))*radius*sqrt((float(i)+0.5)/float(TapCount));
        ivec2 q=clamp(pixel+ivec2(round(delta)),ivec2(0),size-1);
        float other=distanceAt(q);
        // Keep foreground silhouettes from bleeding into distant surfaces, and vice versa.
        float w=1.0-smoothstep(0.06,0.25,abs(z-other)/min(z,other));
        sum+=texelFetch(SceneSampler,q,0).rgb*w;
        weight+=w;
    }
    fragColor=vec4(mix(src.rgb,sum/weight,strength*lifetime()*smoothstep(0.5,1.25,radius)),src.a);
}
