# 地形分层与材质 ID（光影核心第一批验收）

把 `client_scripts/visuals/TerrainDebug.java` 放进 `gdynworld/client_scripts/visuals/`，`shaders/` 下四个文件放进 `gdynworld/shaders/`，`lang/` 里的键追加到 `gdynworld/server_scripts/lang/`。

- 橡木原木和橡木共用 `oak_log` 贴图，显示模式 1 下颜色不同（材质 ID 分别是 1、2）。草和小花在所有模式下都摆动（模式 0 只摆动）。
- 模式 2 显示法线（装了带 LabPBR `_n` 法线图的资源包时按它扰动，没有时就是面法线），模式 3 显示原始光照（红 = 方块光，绿 = 天空光，来自顶点 UV2），模式 4 显示贴图内的局部 UV（红绿渐变，每块贴图从 0 到 1；橡木原木顶面和去皮木头的贴图材质偏蓝）。参数在 Esc → 领主纪元设置 → 客户端脚本里改。
- 关掉脚本后地形回到原版着色器，区块重建一次（材质表撤掉）。

图集相关：`.atlasRects()`、`.spriteMaterials()`、`.atlasData(...)` 和 `gdynworld:terrain_atlas.glsl`，F3+T 后会按新图集重算（验收：换资源包、动画水面、旋转 UV 的方块、跨区块接缝）。

接口见 `api/render/TerrainLayers`：`pass(层).shader(id).output(名字, 格式).uniform(...).install()` 换某一层的程序并多输出几张图，后处理用 `terrain:<名字>` 读；`material(键, 方块, 流体)` 分材质，着色器里 `layout(location = 5) in uint MaterialId`。

限制：
- 只在原版区块渲染器下生效。装了 Sodium / Embeddium（装 Iris 就会有 Sodium）时 `TerrainLayers.unavailable()` 返回 `"sodium"`，Iris 光影包开着时返回 `"shader_pack"`，脚本应跳过。
- 材质每代最多 255 种。不写输出的原版批次（实体、方块实体）后画时不会清掉输出图里的旧值：需要准确遮挡时把 `gl_FragCoord.z` 也写一张图，后处理和场景深度比。
- 透明层（水、玻璃）这一批没接，第二批做。
