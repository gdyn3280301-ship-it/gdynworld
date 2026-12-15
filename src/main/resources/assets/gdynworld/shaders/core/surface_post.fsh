#version 150
#moj_import <gdynworld:effect_depth.glsl>
uniform sampler2D SceneSampler;
uniform int TapCount;
in float strength;
out vec4 fragColor;

// Prefer the side with a smaller depth discontinuity at object silhouettes.
vec3 edge(vec3 p,ivec2 pixel,ivec2 stepDir) {
    ivec2 a=pixel+stepDir, b=pixel-stepDir;
    vec3 forward=viewPosition(vec2(a)+0.5,texelFetch(DepthSampler,a,0).r)-p;
    vec3 backward=p-viewPosition(vec2(b)+0.5,texelFetch(DepthSampler,b,0).r);
    return abs(forward.z)<abs(backward.z)?forward:backward;
}

uniform mat4 SceneProjMat;
uniform mat4 InvViewMat;
uniform int SurfaceFlags;
uniform mat4 SunMatrix;
uniform vec3 SunDir;
uniform sampler2D ShadowMap;

float shadeSun(vec3 p,vec3 normal) {
    vec3 world=(InvViewMat*vec4(p,1)).xyz;
    vec3 n=mat3(InvViewMat)*normal;
    float face=dot(n,SunDir);
    if(face<=0.0) return 1.0;
    vec3 q=(SunMatrix*vec4(world+n*0.045,1.0)).xyz*0.5+0.5;
    if(any(lessThan(q,vec3(0.0))) || any(greaterThanEqual(q,vec3(1.0)))) return 1.0;
    vec2 texel=1.0/vec2(textureSize(ShadowMap,0));
    float shade=0.0;
    for(int i=0;i<4;i++){
        vec2 shift=vec2(i&1,i>>1)-0.5;
        float z=textureLod(ShadowMap,q.xy+shift*texel,0.0).r;
        shade+=step(z+0.0006,q.z)*0.25;
    }
    float fade=1.0-smoothstep(17.0,23.0,length(world));
    return 1.0-0.38*shade*fade*smoothstep(0.0,0.3,face)*smoothstep(0.10,0.30,SunDir.y);
}

// Only accept a front-to-back crossing. A foreground depth jump is not a hit.
vec3 reflection(vec3 p, vec3 n, vec3 source) {
    if((mat3(InvViewMat)*n).y<0.94 || -p.z>=24.0) return source;
    vec3 incident=normalize(p);
    float facing=-dot(incident,n);
    if(facing<=0.025 || facing>=0.97) return source;
    vec3 ray=reflect(incident,n);
    vec3 origin=p+n*0.035;
    vec2 size=vec2(textureSize(DepthSampler,0));
    float prev=0.0;
    int steps=TapCount*2;
    for(int i=1;i<=steps;i++) {
        float f=float(i)/float(steps);
        float t=0.06+10.0*f*f;
        vec3 q=origin+t*ray;
        vec4 clip=SceneProjMat*vec4(q,1.0);
        if(clip.w<=0.0 || abs(clip.z)>=clip.w) break;
        vec2 uv=clip.xy/clip.w*0.5+0.5;
        if(any(lessThanEqual(uv,vec2(0))) || any(greaterThanEqual(uv,vec2(1)))) break;
        float depth=texelFetch(DepthSampler,ivec2(uv*size),0).r;
        if(depth>=1.0) { prev=t; continue; }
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
            *(1.0-smoothstep(6.0,10.0,t))*(1.0-smoothstep(12.0,24.0,-p.z));
        float fresnel=0.12+0.48*pow(1.0-facing,3.0);
        return mix(source,textureLod(SceneSampler,uv,0.0).rgb,confidence*fresnel*strength);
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
    vec3 dx=edge(p,pixel,ivec2(1,0)), dy=edge(p,pixel,ivec2(0,1));
    vec3 normal=cross(dx,dy);
    float n2=dot(normal,normal);
    if(n2<1e-20) return;
    normal*=inversesqrt(n2);

    if((SurfaceFlags & 2)!=0) fragColor.rgb=reflection(p,normal,src.rgb);
    if((SurfaceFlags & 4)!=0) fragColor.rgb*=shadeSun(p,normal);
    if((SurfaceFlags & 1)==0) return;
    const float radius=0.68;
    float px=length(viewPosition(gl_FragCoord.xy+vec2(1,0),z)-p);
    float reach=clamp(radius/max(px,0.0001),2.0,30.0);
    float occlusion=0.0;
    // Stable spiral, no per-frame noise. Reject surfaces outside the local radius.
    for(int i=0;i<TapCount;i++) {
        float angle=float(i)*2.39996323;
        float r=1.0+(reach-1.0)*(float(i)+0.5)/float(TapCount);
        ivec2 q=pixel+ivec2(round(vec2(cos(angle),sin(angle))*r));
        if(any(lessThan(q,ivec2(0))) || any(greaterThanEqual(q,size))) continue;
        float depth=texelFetch(DepthSampler,q,0).r;
        if(depth>=1.0) continue;
        vec3 delta=viewPosition(vec2(q)+0.5,depth)-p;
        float d2=dot(delta,delta);
        float facing=max(0.0,(dot(normal,delta)-0.008)*inversesqrt(max(d2,1e-8))-0.06);
        occlusion+=facing*max(0.0,1.0-d2/(radius*radius));
    }
    float shade=min(0.32,occlusion*1.65/float(TapCount))*fade;
    float highlight=max(src.r,max(src.g,src.b));
    fragColor.rgb*=1.0-shade*strength*(1.0-smoothstep(0.82,1.0,highlight));
}
