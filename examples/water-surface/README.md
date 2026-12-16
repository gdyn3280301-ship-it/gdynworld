# 水面与透明层（光影核心第二批验收）

把 `client_scripts/visuals/WaterSurface.java` 放进 `gdynworld/client_scripts/visuals/`，`shaders/` 下六个文件放进 `gdynworld/shaders/`，`lang/` 里的键追加到 `gdynworld/server_scripts/lang/`。参数在 Esc → 领主纪元设置 → 客户端脚本里改。

- **只改水（07）**：半透明层换成 `water_surface`，按 `MaterialId` 只处理水，玻璃、冰、彩色玻璃调 `terrain_vanilla(...)`，应和原版完全一样。显示 0 时连水也照原版，用来对比通道本身有没有改变画面。
- **水厚度（08）**：显示 1，水的颜色按 `OpaqueDepthSampler`（不透明物体画完时的深度）算出的厚度变深，浅滩透、深处暗；水底的箱子、实体也算在不透明深度里。
- **流向和液面（07）**：显示 2 把流动水面按流向着色（静止水灰色），显示 3 侧面红、顶面绿（越高越亮）、含水台阶 / 楼梯里的水蓝；相机在水下时变暗（`CameraMedium`）。
- **最近透明深度（08）**：`water_depth` 用 MIN 混合写 `gl_FragCoord.z`，后处理读 `terrain:water_depth`。显卡不支持逐目标混合时退回 REPLACE（日志有一行提示），半透明面本来就从远到近画，结果基本一致。
- **深度写入（08）**：「半透明层写深度」关掉后，水后面的粒子、雨不再被水面挡住，用来检查开关是否生效、关掉后是否恢复。
- **介质（09）**：`water_medium` 在相机位于水、熔岩、细雪里时加一层对应颜色的暗角。
- **手持物阶段（10）**：`hand_rim` 在 HAND 阶段（编号 11）给第一人称的手和物品描边，贴墙时边更亮（读 `WorldDepthSampler`）。F1、背包、菜单不应带描边或暗角之外的改动。

验收：水、熔岩、玻璃、冰、含水台阶、流动边界；水上 / 水下看粒子和雨；交叉的玻璃板；切到下界、末地看 `CameraMedium` 和天空；F5、F3+T、关掉脚本后画面回到原版。

限制：
- 只在原版区块渲染器下生效（装 Sodium / Embeddium 时 `TerrainLayers.unavailable()` 返回原因，脚本跳过）。
- 不透明深度只有一层：玻璃后的水、多层透明叠加的厚度不能完整还原。
- 粒子和天气不在地形通道里，这一批只给它们深度（不透明深度和自己写的透明深度），没有替换它们的程序。
