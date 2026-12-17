// 多层透明的厚度：在半透明地形通道里同时写三个输出，后处理就能算「视线穿过透明物的总厚度」和层数。
// 通道这样声明（TerrainLayers.Builder.output）：
//   .output("front", Format.R32F, Blend.MIN, 1, 0, 0, 0)    // 最近一层的深度（清为 1）
//   .output("back",  Format.R32F, Blend.MAX, 0, 0, 0, 0)    // 最远一层的深度（清为 0）
//   .output("count", Format.R16F, Blend.ADD, 0, 0, 0, 0)    // 层数
// 片元里：thickness_write(frontOut, backOut, countOut); 后处理读 terrain:front / terrain:back / terrain:count，
// 用 thickness_linear 把两头换成线性距离相减（中间有空腔时是上界；层数可以按每层平均厚度修正）。
// 逐目标混合要 OpenGL 4.0（TerrainLayers.perTargetBlend()），不支持时只能拿到最后写入的一层。

void thickness_write(out float front, out float back, out float count) {
    front = gl_FragCoord.z;
    back = gl_FragCoord.z;
    count = 1.0;
}

// 深度缓冲值（0～1）换成到相机的线性距离；near / far 是投影的近远平面。
float thickness_linear(float depth, float near, float far) {
    float z = depth * 2.0 - 1.0;
    return 2.0 * near * far / (far + near - z * (far - near));
}

// 总厚度（方块单位）。front >= back 表示这个像素没有透明面。
float thickness_span(float front, float back, float near, float far) {
    if (front >= back) return 0.0;
    return thickness_linear(back, near, far) - thickness_linear(front, near, far);
}
