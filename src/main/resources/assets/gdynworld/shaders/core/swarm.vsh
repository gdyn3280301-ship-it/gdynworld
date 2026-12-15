#version 150
#moj_import <gdynworld:effect_blocks.glsl>
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform vec3 Center;
uniform float EffectRadius;
uniform vec4 Params;
uniform float Time;
uniform float Progress;
uniform vec4 Tint;
out vec2 offset;
out vec4 tint;

float random01(uint n) {
    n = (n ^ (n >> 16u)) * 0x7feb352du;
    n = (n ^ (n >> 15u)) * 0x846ca68bu;
    return float(n ^ (n >> 16u)) / 4294967296.0;
}
void main() {
    const vec2 corners[6]=vec2[6](vec2(-1,-1),vec2(1,-1),vec2(1,1),vec2(-1,-1),vec2(1,1),vec2(-1,1));
    offset=corners[gl_VertexID];
    uint seed=uint(gl_InstanceID)*4u+1u;
    bool falling=Params.z<0.0;
    float rate=Params.z!=0.0?min(abs(Params.z),10.0):0.42;
    float age=fract(Time*rate+random01(seed));
    float angle=6.2831853*random01(seed+1u);
    float radius=sqrt(random01(seed+2u))*EffectRadius;
    float size=(Params.y>0.0?min(Params.y,0.5):0.035)*(0.5+random01(seed+3u));
    vec3 delta;
    if(falling) {
        float reach=min(EffectRadius,3.0);
        delta=vec3(cos(angle),0,sin(angle))*(reach*sqrt(random01(seed+2u)));
        ivec3 cell=ivec3(floor(GridCenter+delta));
        float drop=reach*age*age;
        for(int i=0;i<4;i++,cell.y--) {
            if(!blocked(cell)) continue;
            float floorDist=GridCenter.y-float(cell.y+1)-size;
            if(floorDist<0.0) { gl_Position=vec4(2,2,2,1); return; }
            if(drop>floorDist) {
                float impact=sqrt(floorDist/max(reach,0.0001));
                float remaining=age-impact;
                float bounce=impact*clamp(Params.w,0.0,0.95);
                drop=floorDist;
                for(int j=0;j<3;j++) {
                    if(remaining<=2.0*bounce) {
                        drop-=reach*remaining*(2.0*bounce-remaining);
                        break;
                    }
                    remaining-=2.0*bounce;
                    bounce*=clamp(Params.w,0.0,0.95);
                }
            }
            break;
        }
        delta.y=-drop;
    } else {
        angle+=age*(Params.w!=0.0?Params.w:3.0);
        radius*=sin(age*3.14159265);
        delta=vec3(cos(angle)*radius,(2.0*age-1.0)*EffectRadius,sin(angle)*radius);
    }
    vec4 p=ModelViewMat*vec4(Center+delta,1);
    p.xy+=offset*size;
    gl_Position=ProjMat*p;
    tint=vec4(Tint.rgb,Tint.a*sin(age*3.14159265)*(1.0-smoothstep(0.75,1.0,Progress)));
}
