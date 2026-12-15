uniform mat4 BlockMask;
uniform vec3 GridCenter;

bool blocked(ivec3 cell) {
    if(any(lessThan(cell,ivec3(0))) || any(greaterThanEqual(cell,ivec3(8,6,8)))) return false;
    int bits=int(BlockMask[cell.x>>1][cell.z>>1]);
    int bit=((cell.x&1)+2*(cell.z&1))*6+cell.y;
    return (bits & (1<<bit))!=0;
}