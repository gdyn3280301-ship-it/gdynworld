// Raw block and sky levels in [0,15], relative to the stream origin.
uniform uvec4 StreamLights[24];
uniform vec3 LightCenter;
uniform float SkyDarken;
vec2 streamLight(vec3 position) {
    vec3 p = position + LightCenter;
    if (any(lessThan(p,vec3(0))) || any(greaterThanEqual(p,vec3(8,6,8)))) return vec2(0);
    ivec3 c = ivec3(floor(p));
    int i = (c.z*8+c.x)*6+c.y;
    uint v = StreamLights[i>>4][(i>>2)&3] >> uint((i&3)*8);
    return vec2(v&15u,(v>>4u)&15u);
}
