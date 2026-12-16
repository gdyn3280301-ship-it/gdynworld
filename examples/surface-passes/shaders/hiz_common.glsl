// Clip the final 2x2 block at odd borders. Duplicate edge samples preserve extrema.
vec2 depthBounds(ivec2 p) {
    ivec2 edge=textureSize(HIZ_INPUT,0)-1;
    vec2 a=texelFetch(HIZ_INPUT,min(p,edge),0).HIZ_PAIR;
    vec2 b=texelFetch(HIZ_INPUT,min(p+ivec2(1,0),edge),0).HIZ_PAIR;
    vec2 c=texelFetch(HIZ_INPUT,min(p+ivec2(0,1),edge),0).HIZ_PAIR;
    vec2 d=texelFetch(HIZ_INPUT,min(p+ivec2(1,1),edge),0).HIZ_PAIR;
    return vec2(min(min(a.x,b.x),min(c.x,d.x)),max(max(a.y,b.y),max(c.y,d.y)));
}
