vec3 unitOr(vec3 v, vec3 fallback) {
    float q = dot(v,v);
    return q > 1e-16 ? v * inversesqrt(q) : fallback;
}

vec3 directLight(vec3 n, vec3 v, vec3 dir, vec3 diffuse, vec3 f0, float rough) {
    vec3 l = unitOr(dir,vec3(0));
    float nl = max(dot(n,l),0.0);
    float nv = max(dot(n,v),0.001);
    vec3 h = unitOr(v+l,n);
    float nh = max(dot(n,h),0.0);
    float a2 = rough*rough*rough*rough;
    float d = nh*nh*(a2-1.0)+1.0;
    float ggx = a2 / max(d*d,1e-8);
    float k = (rough+1.0)*(rough+1.0)/8.0;
    float vis = 0.25 / (mix(nv,1.0,k)*mix(nl,1.0,k));
    vec3 f = mix(f0,vec3(1),pow(clamp(1.0-dot(h,v),0.0,1.0),5.0));
    return nl*((1.0-f)*diffuse + f*ggx*vis);
}

vec2 octFold(vec2 v) {
    return (1.0-abs(v.yx))*mix(vec2(-1),vec2(1),greaterThanEqual(v,vec2(0)));
}

vec4 packSurface(vec3 n,vec2 mr,vec3 color) {
    n/=abs(n.x)+abs(n.y)+abs(n.z);
    vec2 oct=n.z<0.0?octFold(n.xy):n.xy;
    vec2 factors=floor(clamp(mr,0.0,1.0)*255.0+0.5);
    vec3 rgb=floor(clamp(color,0.0,1.0)*vec3(31,63,31)+0.5);
    return vec4(oct*0.5+0.5,dot(factors,vec2(256,1))/65535.0,dot(rgb,vec3(2048,32,1))/65535.0);
}

void unpackSurface(vec4 data,out vec3 n,out float metal,out float rough,out vec3 rgb) {
    vec2 xy=data.xy*2.0-1.0;
    n=vec3(xy,1.0-abs(xy.x)-abs(xy.y));
    if(n.z<0.0) n.xy=octFold(n.xy);
    n=unitOr(n,vec3(0,1,0));
    vec2 bits=floor(data.zw*65535.0+0.5);
    metal=floor(bits.x/256.0)/255.0;
    rough=max(0.12,mod(bits.x,256.0)/255.0);
    rgb=vec3(floor(bits.y/2048.0),mod(floor(bits.y/32.0),64.0),mod(bits.y,32.0))/vec3(31,63,31);
}

vec3 localResponse(vec4 data,vec3 view,vec3 delta) {
    vec3 n,rgb;
    float metal,rough;
    unpackSurface(data,n,metal,rough,rgb);
    vec3 albedo=pow(rgb,vec3(2.2));
    vec3 response=directLight(n,unitOr(view,n),delta,albedo*(1.0-metal),mix(vec3(0.04),albedo,metal),rough);
    return response/(1.0+response*0.35);
}