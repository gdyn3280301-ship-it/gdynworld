// 真实动态速度：屏幕 UV（左下为原点）上的位移，当前减上一帧，去掉两帧各自的投影抖动。
// curClip / prevClip 是同一点这一帧和上一帧的裁剪坐标；jitter 是 FrameJitter（像素：当前 xy，上一帧 zw）；screen 是 ScreenSize。
// 对象通道：prevClip = PrevViewProjMat * vec4(PrevPosition.xyz, 1.0)，PrevPosition.w 为 0 时速度无效。
// 地形通道：prevClip = PrevViewProjMat * vec4(Position + ChunkOffset + PrevCameraDelta, 1.0)（方块不动，只有相机动；会动的草叶自己把上一帧的摆动也算进去）。
// TemporalInfo.x 为 0（上一帧无效：刚进世界、切维度、换视角、窗口变了）时整帧速度都不可信。

vec2 motion_uv(vec4 curClip, vec4 prevClip, vec4 jitter, vec2 screen) {
    vec2 cur = curClip.xy / curClip.w - 2.0 * jitter.xy / screen;
    vec2 prev = prevClip.xy / prevClip.w - 2.0 * jitter.zw / screen;
    return (cur - prev) * 0.5;
}

// 速度换成像素。
vec2 motion_pixels(vec2 uvMotion, vec2 screen) {
    return uvMotion * screen;
}
