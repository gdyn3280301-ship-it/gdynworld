#moj_import <gdynworld:model_light.glsl>
#moj_import <gdynworld:effect_material.glsl>
uniform vec4 MaterialRange;
uniform vec4 Facing;
uniform vec4 BaseFilter;

// Match the original surface, independent of colors produced by earlier passes.
bool selectedMaterial(ivec2 pixel,float depth) {
    if(!materialVisible(pixel,depth)) return false;
    vec3 n,base;
    float metal,rough;
    unpackSurface(texelFetch(MaterialSampler,pixel,0),n,metal,rough,base);
    return metal>=MaterialRange.x && metal<=MaterialRange.y
        && rough>=MaterialRange.z && rough<=MaterialRange.w
        && dot(Facing.xyz,n)>=Facing.w
        && distance(BaseFilter.rgb,base)<=BaseFilter.a;
}
