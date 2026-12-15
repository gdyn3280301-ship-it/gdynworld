#version 150
#moj_import <gdynworld:effect_depth.glsl>
#moj_import <gdynworld:effect_blocks.glsl>
#moj_import <gdynworld:model_light.glsl>
#moj_import <gdynworld:effect_material.glsl>
uniform vec4 Params;
in vec4 vertexColor;
out vec4 fragColor;
uniform mat4 InvViewMat;
uniform vec3 Center;
uniform float EffectRadius;

// Traverse the light-to-receiver segment in local block coordinates.
bool shadowed(vec3 ray) {
    ivec3 cell=ivec3(floor(GridCenter));
    if(blocked(cell)) return true;
    vec3 direction=sign(ray), stride=1.0/max(abs(ray),vec3(1e-7));
    vec3 next=(0.5+direction*(vec3(cell)+0.5-GridCenter))*stride;
    float end=1.0-0.015/max(length(ray),0.015);
    for(int i=0;i<12;i++) {
        float t=min(next.x,min(next.y,next.z));
        if(t>=end) break;
        vec3 axes=step(next,vec3(t));
        cell+=ivec3(direction*axes);
        if(any(lessThan(cell,ivec3(0))) || any(greaterThanEqual(cell,ivec3(8,6,8)))) break;
        if(blocked(cell)) return true;
        next+=stride*axes;
    }
    return false;
}

void main() {
    float z=sceneDepth();
    vec3 p=(InvViewMat*vec4(viewPosition(z),1)).xyz;
    vec3 n=cross(dFdx(p),dFdy(p));
    vec3 delta=Center-p;
    float d2=dot(delta,delta);
    float falloff=1.0-d2/max(0.0001,EffectRadius*EffectRadius);
    if(z>=1.0 || falloff<=0.0) discard;
    float diffuse=max(0.0,dot(n,delta)*inversesqrt(max(1e-24,dot(n,n)*d2)));
    float power=Params.x>0.0?min(Params.x,4.0):0.65;
    vec3 response=vec3(diffuse);
    ivec2 pixel=ivec2(gl_FragCoord.xy);
    if(materialVisible(pixel,z))
        response=localResponse(texelFetch(MaterialSampler,pixel,0),-p,delta);
    if(max(response.r,max(response.g,response.b))<=0.0) discard;
    if(Params.y>0.0 && shadowed(-delta)) response*=1.0-min(Params.y,1.0);
    float weight=max(1e-8,min(1.0,max(response.r,max(response.g,response.b))));
    fragColor=vec4(vertexColor.rgb*power*(response/weight),vertexColor.a*weight*falloff*falloff*lifetime());
}