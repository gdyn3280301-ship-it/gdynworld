#version 150
#moj_import "world_cells.glsl"
#moj_import <gdynworld:effect_depth.glsl>
#moj_import <gdynworld:model_light.glsl>
#moj_import <gdynworld:effect_material.glsl>
uniform sampler2D SceneSampler;
uniform int TapCount;
in float strength;
out vec4 fragColor;

uniform mat4 SceneProjMat;
uniform mat4 InvViewMat;
uniform vec4 Params;
// Filter only the reflected sample. Reject taps crossing a depth discontinuity.
vec3 reflectedColor(vec2 uv,vec2 size,float rough,float travel) {
    vec3 sum=textureLod(SceneSampler,uv,0.0).rgb;
    if(rough<0.24) return sum;
    float z=texelFetch(DepthSampler,ivec2(uv*size),0).r;
    float count=1.0;
    vec2 radius=min(5.0,rough*rough*(3.0+travel*2.0))/size;
    for(int i=0;i<4;i++) {
        vec2 q=uv+radius*(vec2(i&1,i>>1)*2.0-1.0);
        if(any(lessThanEqual(q,vec2(0))) || any(greaterThanEqual(q,vec2(1)))) continue;
        float d=texelFetch(DepthSampler,ivec2(q*size),0).r;
        if(abs(d-z)>max(0.00002,(1.0-z)*0.1)) continue;
        sum+=textureLod(SceneSampler,q,0.0).rgb;
        count+=1.0;
    }
    return sum/count;
}

// Only accept a front-to-back crossing. A foreground depth jump is not a hit.
vec3 reflection(vec3 p, vec3 n, vec3 source) {
    if(-p.z>=24.0) return source;
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    bool model=materialVisible(pixel,sceneDepth());
    // Move a little below the visible surface so a full cube selects its own cell.
    if(UseCells>0.5 && (model || !selectedCell(mat3(InvViewMat)*(p-n*0.008)))) return source;
    float gain=clamp(model?Params.y:Params.x,0.0,1.0);
    if(gain<=0.0) return source;
    float reach=clamp(Params.z,1.0,10.0);
    float metal=0.0,rough=0.0;
    vec3 tint=vec3(1);
    if(model) {
        vec3 worldNormal;
        unpackSurface(texelFetch(MaterialSampler,pixel,0),worldNormal,metal,rough,tint);
        if(metal<0.05 || rough>=0.85) return source;
        n=normalize(transpose(mat3(InvViewMat))*worldNormal);
    } else if((mat3(InvViewMat)*n).y<clamp(Params.w,0.0,1.0)) return source;
    vec3 incident=normalize(p);
    float facing=-dot(incident,n);
    if(facing<=0.025 || (!model && facing>=0.97)) return source;
    float gloss=metal*(1.0-smoothstep(0.12,0.85,rough));
    float grazing=pow(1.0-facing,3.0);
    float fresnel=model?gloss*(0.56+0.32*grazing):0.12+0.48*grazing;
    vec3 filterColor=model?mix(tint,vec3(1),grazing):vec3(1);
    vec3 ray=reflect(incident,n);
    vec3 origin=p+n*0.035;
    vec2 size=vec2(textureSize(DepthSampler,0));
    float prev=0.0;
    vec2 skyUV=vec2(-1);
    int steps=TapCount*2;
    for(int i=1;i<=steps;i++) {
        float f=float(i)/float(steps);
        float t=0.06+reach*f*f;
        vec3 q=origin+t*ray;
        vec4 clip=SceneProjMat*vec4(q,1.0);
        if(clip.w<=0.0 || abs(clip.z)>=clip.w) break;
        vec2 uv=clip.xy/clip.w*0.5+0.5;
        if(any(lessThanEqual(uv,vec2(0))) || any(greaterThanEqual(uv,vec2(1)))) break;
        float depth=texelFetch(DepthSampler,ivec2(uv*size),0).r;
        if(depth>=1.0) {
            if(model && t>0.5 && (mat3(InvViewMat)*ray).y>0.0) skyUV=uv;
            prev=t;
            continue;
        }
        skyUV=vec2(-1);
        float gap=viewPosition(uv*size,depth).z-q.z;
        if(gap<0.0) { prev=t; continue; }
        if(prev==0.0 || gap>t-prev+0.08) break;
        // Refine the crossing before checking thickness at the final pixel.
        for(int j=0;j<4;j++) {
            float mid=(prev+t)*0.5;
            vec3 a=origin+mid*ray;
            vec4 b=SceneProjMat*vec4(a,1);
            vec2 sampleUV=b.xy/b.w*0.5+0.5;
            float z=texelFetch(DepthSampler,ivec2(sampleUV*size),0).r;
            float d=viewPosition(sampleUV*size,z).z-a.z;
            if(z<1.0 && d>=0.0) { t=mid; uv=sampleUV; gap=d; }
            else prev=mid;
        }
        if(gap>0.09 || length(uv*size-gl_FragCoord.xy)<2.0) break;
        vec2 edgeDist=min(uv,1.0-uv);
        float confidence=smoothstep(0.0,0.09,min(edgeDist.x,edgeDist.y))
            *(1.0-smoothstep(0.6*reach,reach,t))*(1.0-smoothstep(12.0,24.0,-p.z));
        vec3 reflected=reflectedColor(uv,size,rough,t)*filterColor;
        return mix(source,reflected,confidence*fresnel*strength*gain);
    }
    if(skyUV.x>=0.0) {
        vec2 edgeDist=min(skyUV,1.0-skyUV);
        float fade=smoothstep(0.0,0.12,min(edgeDist.x,edgeDist.y))*(1.0-smoothstep(12.0,24.0,-p.z));
        return mix(source,filterColor*reflectedColor(skyUV,size,rough,5.0),0.65*fade*fresnel*strength*gain);
    }
    return source;
}

void main() {
    ivec2 size=textureSize(DepthSampler,0);
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    vec4 src=texelFetch(SceneSampler,pixel,0);
    fragColor=src;
    float z=sceneDepth();
    if(z>=1.0 || any(lessThan(pixel,ivec2(1))) || any(greaterThanEqual(pixel,size-1))) return;

    vec3 p=viewPosition(z);
    float fade=1.0-smoothstep(18.0,36.0,-p.z);
    if(fade<=0.0) return;
    vec3 dx=surfaceEdge(p,pixel,ivec2(1,0)), dy=surfaceEdge(p,pixel,ivec2(0,1));
    vec3 normal=cross(dx,dy);
    float n2=dot(normal,normal);
    if(n2<1e-20) return;
    normal*=inversesqrt(n2);

    fragColor.rgb=reflection(p,normal,src.rgb);
}
