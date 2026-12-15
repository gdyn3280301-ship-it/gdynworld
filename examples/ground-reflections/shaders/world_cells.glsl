// WorldMask.java supplies a 3D selection packed into a 2D texture.
uniform sampler2D CellSampler;
uniform vec3 CameraLocal;
uniform float UseCells;

bool selectedCell(vec3 worldOffset) {
    vec4 header=texelFetch(CellSampler,ivec2(0),0);
    if(header.a<0.5) return false;
    vec3 origin=round(header.rgb*255.0);
    ivec3 cell=ivec3(floor(mod(CameraLocal+worldOffset-origin,256.0)));
    ivec2 size=textureSize(CellSampler,0);
    if(cell.x>=size.x || cell.z>=size.x || cell.y>=(size.y-1)/size.x) return false;
    return texelFetch(CellSampler,ivec2(cell.x,1+cell.y*size.x+cell.z),0).r>0.5;
}
