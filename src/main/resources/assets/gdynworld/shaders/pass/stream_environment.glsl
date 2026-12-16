// Local positions are relative to the world-space origin supplied to GpuStream.draw.
uniform uvec4 WorldCells[48];
uniform vec3 WorldCenter;
const int MEDIUM_NONE=0, MEDIUM_WATER=1, MEDIUM_LAVA=2, MEDIUM_OTHER=3;
struct WorldCell {
    bool known;
    bool solid;
    bool opaque;
    int medium;
    float height;
};

WorldCell worldCell(vec3 position) {
    vec3 p = WorldCenter + position;
    if (any(lessThan(p,vec3(0))) || any(greaterThanEqual(p,vec3(8,6,8))))
        return WorldCell(false,false,false,0,0.0);
    ivec3 c = ivec3(floor(p));
    int i = (c.z*8+c.x)*6+c.y;
    uint bits = WorldCells[i>>3][(i>>1)&3] >> uint((i&1)*16);
    return WorldCell((bits&1u)!=0u,(bits&2u)!=0u,(bits&4u)!=0u,
                     int((bits>>3u)&3u),float((bits>>5u)&255u)/255.0);
}

int mediumAt(vec3 position) {
    WorldCell cell = worldCell(position);
    return fract(WorldCenter.y+position.y) < cell.height ? cell.medium : MEDIUM_NONE;
}
