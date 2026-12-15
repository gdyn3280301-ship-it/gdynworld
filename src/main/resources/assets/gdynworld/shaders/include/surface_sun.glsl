uniform mat4 InvViewMat;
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
