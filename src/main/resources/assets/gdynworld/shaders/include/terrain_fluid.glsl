// 流体面的工具（地形通道的片元着色器用）。原版流体所有顶点的法线都朝上，侧面也一样，所以面朝向、流向都从屏幕导数求。
// pos：相机相对位置（Position + ChunkOffset）；uv：图集 UV（不用局部 UV，方向相同）；sectionPos：区段内位置（顶点的 Position）。
#ifndef GDYN_TERRAIN_FLUID
#define GDYN_TERRAIN_FLUID

// 真实面法线，朝向相机一侧（水下看水面得到朝下的法线）。
vec3 terrain_face_normal(vec3 pos) {
    vec3 n = normalize(cross(dFdx(pos), dFdy(pos)));
    return dot(n, pos) > 0.0 ? -n : n;
}

// 水平面（流体顶面，或从下面看到的顶面）：1，侧面：0。
float terrain_fluid_horizontal(vec3 faceNormal) {
    return step(0.5, abs(faceNormal.y));
}

// 这一格里液面的高度 0～1（满格 = 1）。顶面上逐像素插值，侧面上是这个像素的高度。
float terrain_fluid_level(vec3 sectionPos) {
    return sectionPos.y - floor(sectionPos.y - 0.001);
}

// 贴图 +v 方向在世界里的方向（单位向量；导数退化时为 0）。原版流动贴图按流向旋转，顶面上它就是水流的方向；
// 侧面上是向下。静止贴图不旋转，在顶面上恒为 +Z，要区分静止 / 流动请给 *_flow 贴图登记贴图材质（TerrainLayers.spriteMaterial）。
vec3 terrain_fluid_flow(vec3 pos, vec2 uv) {
    vec3 dp1 = dFdx(pos), dp2 = dFdy(pos);
    vec2 du1 = dFdx(uv), du2 = dFdy(uv);
    float det = du1.x * du2.y - du1.y * du2.x;
    if (abs(det) < 1e-14) return vec3(0.0);
    vec3 b = (dp2 * du1.x - dp1 * du2.x) / det;
    float len = length(b);
    return len > 1e-8 ? b / len : vec3(0.0);
}

#endif
