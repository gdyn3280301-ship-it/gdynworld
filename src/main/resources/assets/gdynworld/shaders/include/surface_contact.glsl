float contactShade(vec3 p, vec3 normal, ivec2 pixel, ivec2 size, float z, float fade, vec3 source) {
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
    float highlight=max(source.r,max(source.g,source.b));
    return 1.0-shade*strength*(1.0-smoothstep(0.82,1.0,highlight));
}
