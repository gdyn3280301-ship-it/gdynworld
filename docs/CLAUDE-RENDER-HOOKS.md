# 自定义光影的核心接口需求

[文档索引](INDEX.md) · 渲染、模型与声音 · 需求对照

核对深度、材质、相机和渲染挂点的来源。具体效果归外部脚本及着色器。

相关文档　[渲染管线与物理物体](RENDER-PLAN.md)

**本页导航**

- [1　当前开发基线](#sec-1)
- [2　长期架构约束：分层设计，预留 Vulkan 迁移路径](#sec-2)
- [3　P0　Iris 与 Sodium 共存（Claude 待办）](#sec-3)
- [4　先复用现有能力](#sec-4)
- [5　第一批 P0　地形、材质与场景附件](#sec-5)
- [6　第二批 P1　水体、透明层、天空与环境](#sec-6)
- [7　第三批 P1　实体、运动、阴影与光源](#sec-7)
- [8　只需引擎资源接口的部分](#sec-8)
- [9　每一批都要满足的约束](#sec-9)

<a id="sec-1"></a>

## 1　当前开发基线

Minecraft 1.21.1 + NeoForge 21.1.267。Sodium 0.8.13、Iris 1.8.14-beta.1、[Iris Flywheel Compat 2.4.0](https://modrinth.com/mod/iris-flw-compat/version/6ZQz5Ow2)、Sable 2.0.6、Create 6.0.10、航空学 1.3.3 已在隔离世界联合启动。以下旧记录中 Sodium 0.6 的接口说明仅为历史记录。核心只编译引用 Sodium，不把这些第三方 JAR 放进发布包。运行 `test/sable/mixed.ps1 -Install` 可安装到两个开发客户端。Iris、Sodium 和 Iris Flywheel Compat 仅安装到客户端。

Iris 开包时由 Iris 接管世界光影，关包时使用 Sodium 地形适配。额外视图绘制前后清理对应区域的实心和镂空批次，避免不同视角复用相机相关的命令。用 `./gradlew -I test/sable/smoke.gradle -PwithAeronautics -PmixedRender runClient` 验证关包路径。加 `-PexpectedPipeline=ON` 验证开包路径。测试使用 build/sable-smoke 下分开的客户端目录，每次创建同种子的临时世界。开包使用 test/sable/shaders 的最小光影包，提供地形、方块和最终输出程序。进世界放置机械动力传动杆后检查方块实体、Flywheel 后端与 Veil 着色器。此测试不衡量复杂光影包的帧率。

- Flywheel 保持默认后端选择。Iris Flywheel Compat 负责光影包适配，未安装时核心不会强制启用不支持的后端。以进世界后的 `SABLE_SMOKE Flywheel enabled` 为准，标题页切换到 `flywheel:instancing` 仍有实例化加速。
- Iris Flywheel Compat 2.4.0 声明的 `accesstransformer.cfg` 位于 `META-INF/`。NeoForge 在核心加载前解析模组元数据。开发安装脚本验证原包 SHA-256 后，只纠正本地副本中 `neoforge.mods.toml` 的文件路径。原包保存在 `build/mixed`，修正后的客户端副本位于 `build/mixed/dev`。勿同时安装两个副本。发布包不含此第三方模组。
- Veil 枚举着色器参数时，Flywheel 的 uniform 块成员没有独立位置。客户端在程序链接阶段按 `GL_UNIFORM_BLOCK_INDEX` 判断，块成员继续由缓冲区管理，普通参数仍由 Veil 检查。仅在 Veil 的查询循环结构匹配时生效。开包回归检查路径错误、缺失参数、跳过绘制、关闭加速和无效 GL 操作。
- Veil 4.3.2 的 `veil:light/indirect_sphere` 使用 GLSL 410 和扩展，在 Intel Xe 30.0.101.1692 上编译器拒绝 readonly。VeilComputeMixin 只在支持 OpenGL 4.3 时把该程序的 410 core 声明提升到 430 core。升级 Veil 后优先复查是否可移除。

GLB 内嵌 PNG 由 GlbTexture 管理，按需生成一次 mip 链并同时设置采样 LOD 与图像层级。各向异性由显卡上限约束。不支持时退回三线性。切换关闭会禁用 mip 采样，已生成的层随模型纹理释放。外部共享纹理保持原来的过滤方式。

目标版本为 Minecraft 1.21.1、NeoForge 21.1.267。用户授权 Claude 接手后续渲染核心。本文是待办，未勾选项均未验收。目标是让 GdynWorld 外部脚本、模型与热重载 GLSL 能独立制作完整光影。要和 Iris（连同它依赖的 Sodium）共存：装了 Iris 时不崩、不黑屏，Iris 光影包开着时让出相关能力；OptiFine 不考虑（2026-12-16 用户确认）。

<a id="render-layers"></a>

<a id="sec-2"></a>

## 2　长期架构约束：分层设计，预留 Vulkan 迁移路径

用户要求从双地形后端开始保持渲染分层，方便以后迁移到使用 Vulkan 的游戏版本。本轮仅记录设计方向，不提前实现 Vulkan，不要求一次重写现有 OpenGL 代码。

**原版与 Sodium 决定几何数据从哪里来，OpenGL 与 Vulkan 决定 GPU 工作如何执行。** 两个选择独立建模。Iris 光影开关决定谁接管世界光影，单独处理。不要把三者合并成一个互斥的后端枚举。

| 层 | 职责与边界 |
|---|---|
| 外部光影包与脚本组件 | 通过继承、组合和公共脚本库定义算法、效果、参数及质量策略。按能力选功能，不按显卡 API 或模组名称分叉。 |
| 通用渲染接口与调度 | 稳定定义阶段、视图、材质语义、逻辑资源、读写依赖、历史、预算和生命周期。声明输入输出与用途，由执行层决定如何绑定和同步。 |
| 游戏与地形接入 | 隔离版本挂点、原版与 Sodium 的网格来源、顶点解码、可见性和批次提交。优先借用游戏现有资源，明确只读范围与所有权，避免复制整份几何。 |
| GPU 执行 | 当前由 OpenGL 实现，未来按游戏提供的图形接口增加或替换为 Vulkan 实现。资源分配、程序编译、管线状态、同步、计时和安全释放留在这一层。 |

新增接口按以下原则审查：

- 公共脚本 API 使用逻辑资源名、描述和受生命周期管理的句柄，不暴露 GL 纹理编号、FBO、纹理单元或 Vulkan 原生对象。外借资源不能由脚本销毁。
- 明确约定 UV 原点、深度范围、矩阵空间、运动方向和颜色空间。着色器公共输入保持语义一致，平台差异集中到资源绑定、着色器前置代码和编译流程。现有 GLSL 可能需要移植，不承诺直接跨平台运行。
- 通道声明读取、写入、清除、保留及历史需求，避免依赖隐式全局状态。资源可复用或销毁的时机由执行层判断，不能假定 CPU 提交完毕即代表 GPU 已用完。
- 按实际功能逐步提取边界。首个验收用同一份脚本在原版和 Sodium 上跑通地形材质与离屏合成。后续迁移优先替换版本接入和 GPU 执行，保留脚本层的效果组合、资源名和参数契约。

<a id="iris-sodium"></a>

<a id="sec-3"></a>

## 3　P0　Iris 与 Sodium 共存（Claude 待办）

**用户明确目标**　未安装 Sodium、仅安装 Sodium、安装 Sodium 和 Iris 但关掉 Iris 光影包，这三种环境必须能运行同一套完整的 GdynWorld 光影。玩家无需卸载 Sodium，光影作者无需分发两个版本。仅在 Iris 光影包开启时让出世界管线。按能力降级只用于异常保护，不能作为受支持 Sodium 版本的交付结果。本节是设计和验收要求，尚未实机验证。

| 运行条件 | GdynWorld 可保留 | 必须让出的部分 |
|---|---|---|
| 原版区块渲染，自定义渲染开启 | 现有全部受支持能力 | 设备或当前目标不支持的功能 |
| 受支持的 Sodium，Iris 未装或光影包关闭 | Sodium 负责区块网格、剔除、排序与提交，GdynWorld 负责材质、光照、阴影、独立视图及合成 | 不走原版区块 VBO 路径，不强制关闭 Sodium |
| Iris 光影包开启 | 玩法、HUD、原版粒子及走原版提交路径的模型。其余逐条实测放行 | 世界投影偏移、HDR 交换、主场景读写、几何程序替换、额外世界视图和重复的阴影、雾、TAA、泛光等合成 |
| Iris 状态未知、加载中或查询异常 | 同光影包开启的保守路径，记录诊断 | 不猜测可用性，资源重载或新世界稳定后重新探测 |

### 先做双地形后端验证

**第七十九批已实现第 1、3 步（地形分层，待实机）**：`ShaderChunkRendererMixin`（`gdynworld.sodium.mixins.json`，插件只在 Sodium 0.6.x 时应用）在 `activeProgram` 赋值后换程序；`SodiumGlsl` 生成前置代码；`SodiumPrograms` 包成 Sodium 的 `GlProgram`，接口里设 Sodium uniform、脚本采样器挪到 2 号单元起、`setupState` / `resetState` 接多输出和恢复。额外视图、逐面材质、Sodium 阴影视锥未做。

**第八十一批已实现第 2、3、5 步（待实机）**：地形接入层 `TerrainAccess`（原版 `VanillaTerrain` 读 ViewArea，Sodium `SodiumViews` 按视图视锥从 `sectionByPosition` 挑已建区段、建自己的 `ChunkRenderList`、用 Sodium 区块渲染器画实心和镂空；正交视图把 Sodium 相机放在光源侧做面剔除；精美画质下 Sodium 设渲染状态后重绑视图目标），`RenderViews` / `TerrainViews` 只经过它，Sodium 下 `RENDER_VIEWS` 放行。材质编号写进 Sodium 紧凑顶点材质字节的高 5 位（`SodiumMeshingTaskMixin` 钉表、`SodiumBlockRendererMixin` 方块和逐面、`SodiumFluidRendererMixin` 流体、`SodiumCompactVertexMixin` 编码），`MaterialId` 解码最大 31，`TerrainLayers.materialLimit()` 报当前后端上限。

**Claude 核对的 Sodium 0.6.13 接口（2026-12-16，供第 1、3 步实现）**：`ShaderChunkRenderer.begin` 先算 `ChunkShaderOptions`，`compileProgram` 结果写进 `activeProgram`（Iris 在这次调用上重定向），再 `bind()` 和 `setupState()`；`end` 先 `resetState()` 再 `unbind()`。计划在 `activeProgram` 赋值之后换成自有程序（不碰 `compileProgram` 本身和 Sodium 的程序表），`begin` 结束时绑输出帧缓冲和脚本 uniform，`end` 开头恢复。自有程序由同一份 BLOCK 着色器加前置代码生成：`a_Position`（20 位 ×3 压缩）/ `a_Color` / `a_TexCoord`（15 位 + 偏移符号）/ `a_LightAndData`（光照 xy、Sodium 材质位、绘制号）解码成 `Position`（含区段在区域内的偏移）、`Color`、`UV0`（乘 `u_TexCoordShrink`）、`UV2`；`ChunkOffset` → `u_RegionOffset`，`ModelViewMat` / `ProjMat` / `Sampler0` / `Sampler2` / 雾 uniform 映射到 Sodium 的 `u_*`，`ColorModulator` 恒为 1。Sodium 要求 `u_ModelViewMatrix`、`u_ProjectionMatrix`、`u_RegionOffset`、`u_TexCoordShrink`、`u_BlockTex`（单元 0）、`u_LightTex`（单元 1）、四个雾 uniform 都存在，前置代码保证它们不被优化掉；脚本自己的采样器从单元 2 起。Sodium 顶点没有法线和我们的材质字节：`Normal` 为 0、`MaterialId` 为 0，逐面材质按第 3 步沿 `ChunkBuilderMeshingTask` 另加。

本地核对的基线为 creation-expansion/run/client/mods-disabled 下的 sodium-neoforge-0.6.13.jar 与 iris-neoforge-1.8.12.jar。两者当前停用。已用 jar 和 javap 核对入口，未验证 Mixin 合并后的调用顺序。以下内部类名只针对该基线，不是稳定公共 API。

1. [ ] 先做最小实机验证。SodiumWorldRenderer.drawChunkLayer → RenderSectionManager.renderLayer → ShaderChunkRenderer.begin / compileProgram。Iris 1.8.12 的 MixinShaderChunkRenderer.redirectIrisProgram 已处理程序选择，没有取得 Iris 程序时调用 compileProgram。优先在该方法的返回边界尝试选择自有程序，先在实机确认两条路径都经过这里。不要对 begin 中同一次调用再写竞争性的 Redirect。核对 DefaultChunkRenderer 的实际绑定、缓存、矩阵与区域偏移上传。只改 solid 的颜色，再试单类植被顶点位移，验证开关 Iris 后原地恢复。
2. [ ] 同一套脚本契约，两个原生执行路径。扩展已有 TerrainPasses / TerrainViews，按实际区块渲染器选择原版或 Sodium。将地形层枚举、材质查询、程序选择、视图绘制、资源释放作为最小边界。Sodium 专有类和注入只在该模组存在且版本通过探测时加载。不要在公共 API 引用其类型，不引入第二套脚本运行时。原版路径保持独立，未安装 Sodium 的客户端和专服都必须能启动。
3. [ ] 统一顶点语义。核对 CompactChunkVertex、ChunkShaderInterface、ChunkShaderOptions 和实际顶点格式。分别提供顶点解码前置代码，向同一份外置 GLSL 传入相机相对坐标、UV、颜色、光照、材质键和层标记。保留 Sodium 的区域偏移、雾、镂空阈值、多绘制提交和透明排序。先验证使用图集的基础材质，再沿 ChunkBuilderMeshingTask 和 ChunkModelBuilder 保留逐面索引，覆盖相同 sprite 不同状态、流体、重建和缓冲搬迁。不能假定原版顶点格式，也不能把后端原始 shader 当作跨后端脚本契约。
4. [ ] 输出与生命周期。GdynWorld 自有程序与原程序分开缓存，键包含后端、顶点布局、层、选项、资源代和目标布局。不覆盖 Sodium 缓存，不销毁它的程序。MRT 和不透明快照要包住实际 draw。批次结束恢复 framebuffer、draw buffers、程序、纹理和 Sodium 状态缓存。F3+T、切换 Iris、区块上传和资源重载均不得沿用旧布局。
5. [ ] 阴影和副视图单独验收。RenderSectionManager.getRenderLists() 是主相机的可见集，不能拿它当全部已加载区块。为光源和副相机建立独立视锥与区域绘制列表，优先借用现有已上传网格和区域批次。不得覆盖主视图的可见性、遮挡历史或排序状态，不递归渲染整世界，不常驻第二份全世界网格。验收背后的建筑在镜头内投影，后视镜能看到主视锥外建筑，转身和卸载后无残影。
6. [ ] 交付门槛。同一份测试包、同一种子和相机路径，三种环境逐项对照地形材质和 ID、植被变形、透明水面、实体遮挡、阴影、副视图、HDR、时域重投影和 Hi-Z。记录可用能力、画面差异、帧耗、显存、区块构建和上传成本。再在 Iris 开启 → 关闭 → 开启过程中检查无双重绘制，关包后无需重启即可恢复。未知版本先保留安全退出和明示诊断，不能将其他区块模组自动视作已支持的 Sodium。

### 所有权与切换

1. [x] 统一探测（Claude 2026-12-16 第七十八批：RenderMode 区分 NONE / OFF / ON / UNKNOWN，接口没拿到或查询异常时前 20 帧每帧重试、之后每 600 帧一次；每个主帧开头 RenderFrameEvent.Pre 取一次；地形后端 VANILLA / SODIUM（0.6.x）/ OTHER 启动时定一次，TerrainPasses 和 TerrainViews 共用；isRenderingShadowPass 已接；待实机）。沿用 RenderMode 对 Iris 公开 API 的可选调用，区分未安装、关闭、开启和未知。当前 find() 首次失败或 queryFailed 后本进程无法恢复，改为在安全边界有限重试。每主帧只取一次状态，关闭光影包也要独立检查区块后端。合并 TerrainPasses.replaced 和 TerrainViews.replaced 的判断，目前两者对 Rubidium 的名单不同。
2. [~] 统一能力判定（已做：RenderCapabilities + 公开 RenderSupport.reasons / available / onChange / version，TerrainLayers、ObjectLayers、RenderViews 的 unavailable() 和地形实际替换走同一套规则，原因按自定义渲染开关 → 光影包 → 地形后端排列；RenderHooks、ShaderFx、GpuStream 还没接）。让 TerrainLayers、ObjectLayers、RenderViews、RenderHooks、ShaderFx、GpuStream 和实际执行入口共享规则。保留已有 unavailable()，另向脚本提供可同时读取的原因集合、状态代号和变化通知。避免 sodium 先返回掩盖 shader_pack。核对 TerrainPasses.unavailable 和实际替换是否一致遵守自定义渲染总开关。主目标、视口和附件仍在使用时实时检查。
3. [ ] 排查绕过路径。逐条检查 ShaderFx.drawNow、普通世界网格和广告牌、renderScreen、模型合批及客户端 renderStage。不能仅保护内置光效。区分纯 HUD、原版提交和直接 GL 绘制。外部阴影或辅助视图不能推进世界历史、更新粒子模拟或重复触发脚本。若目标版本的公开接口可识别阴影视图则使用，否则无法确认主视图时跳过相关操作。
4. [~] 热切换（已做：所有权变了在帧边界作废 FrameHistory、命名目标历史、场景快照和额外视图，脚本注册保留；释放独占资源、取消旧代上传没做）。只在主帧边界切换所有权，已开始的帧必须走 finally 恢复投影、排序、附件和 GL 状态。失去能力时停止提交、使 FrameHistory 与 PostTargets 历史失效、释放独占资源并取消未完成的旧代上传。保留脚本注册和用户选择。恢复时按需重建，首帧禁用旧历史和抖动。不要清空全部脚本或重复注册效果。
5. [ ] 将 TerrainPasses、TerrainViews、ViewPasses 中按 Sodium 存在直接拒绝的判断，逐项替换为所选后端的能力判定。只有该项通过实机验证才解除保护。IrisApi.isShaderPackInUse() 判断世界光影所有权，isRenderingShadowPass() 用于排除 Iris 阴影重入。Iris 开包或异常时，缺少安全场景输入的技能可用原版粒子或原版模型保留预警。依赖链整组停用，防止只跳过生产者却留下消费者或投影偏移。

### 验收矩阵

分别测试纯 NeoForge、仅 Sodium、Iris 与 Sodium 同装但光影关闭、光影开启、光影加载失败。记录具体版本和光影包。每组跑同一场景，包含 NPC、技能预警、地形替换、HDR、TAA、阴影和副视图。在同一世界反复开关光影、换包、F3+T、切维度和调整窗口，核对无黑屏、地形消失、双重曝光、残留抖动或重复模拟。检查切换后脚本句柄仍可关闭，显存与绘制次数回到稳定值。补充无 Iris 依赖的状态机测试，特别覆盖查询失败后恢复和同帧状态一致性。

<a id="sec-4"></a>

## 4　先复用现有能力

- 先读 [协作约定](../COLLABORATION.md)、[后处理手册](../examples/surface-passes/README.md) 和 [时域示例](../examples/temporal/README.md)。核对当前工作树，前三阶段有未提交文件。离屏通过不代表游戏内已验收。
- 已有 LevelRendererMixin.renderLevel 包装、WorldPass 的 HDR 与投影恢复、RenderHooks 的天空天气等通道、WorldDraw 的六个几何阶段、ShaderFx / PostStages 的十一个屏幕阶段（OPAQUE 不透明边界、HAND 手持物之后是 2026-12-16 加的）。优先扩展它们。AFTER_LEVEL 已在 HDR 映射之后，前置合成用 BEFORE_TONE。
- 已有 SceneSnapshot、PostTargets、PbrBuffer、TerrainViews、ViewReuse、FrameHistory、RenderMetrics。已有 GLB 材质、单太阳投影、一份独立方向深度、一台副相机、相机速度与脚本 Hi-Z。当前仍缺原版逐面材质、独立流体、全场景动态速度和可编排的几何输出。
- 下面是语义挂点清单。先检查本地映射和 NeoForge 事件，已有事件能提供正确边界就直接复用。列出的类和方法是排查入口，不要求每行都加 Mixin。特别要验证真正提交 GPU 绘制的时刻，不能把提交顶点的回调当成绘制完成。

<a id="sec-5"></a>

## 5　第一批 P0　地形、材质与场景附件

| 待办 | 原版入口 | 核心需要开放的能力和验收 |
|---|---|---|
| [ ] 01 地形分层绘制（Claude 2026-12-16 已实现：TerrainLayers.pass，待实机） | LevelRenderer.renderSectionLayer(RenderType, double, double, double, Matrix4f, Matrix4f) | 在层状态设置之后、实际 shader 绑定和区块绘制之前选择脚本程序，层结束可靠恢复。区分 solid、cutout_mipped、cutout、translucent、tripwire。复用原版区块网格、视锥、排序、纹理图集、ChunkOffset、光照、雾与矩阵。验收仅替换一种层，其他层保持原样，关停当帧恢复。 |
| [ ] 02 逐面材质来源（已实现：按方块状态 / 流体分材质，写进 BLOCK 格式空字节，顶点属性 5，每代 255 种；逐面、逐 sprite 区分未做，待实机） | SectionCompiler.compile 实际执行的重载，BlockRenderDispatcher.renderBatched / renderLiquid，烘焙面写入 VertexConsumer 的位置 | 在方块状态、面、sprite、UV 和流体信息仍可取得时解析稳定资源键，映射到本代紧凑材质索引。普通贴图可先走图集查表。共用同一 sprite 的不同方块、状态和多材质模型必须能区分。仅有订阅时增加旁路顶点数据或独立批次，不全局改原版顶点格式。工作线程只读不可变映射，不调用脚本或 GL。 |
| [ ] 03 图集与材质资源（Claude 2026-12-16 已实现：矩形表 AtlasRects、贴图材质 AtlasMaterial、后缀配套数据图集 atlasData、terrain_atlas.glsl 的局部 UV 与屏幕导数切线基；区块编译按代钉住材质表；数组纹理、动画帧号、逐帧数据图未做，待实机） | TextureAtlas 重建、资源重载监听、区块网格上传与释放 | 暴露 sprite 矩形、局部 UV、动画帧、切线基来源、独立数据贴图和可选数组纹理。颜色与线性数据分开。材质索引表和网格按代匹配，异步旧任务不得覆盖新代。仅改参数或 GLSL 不重建区块。验收 F3+T、动画水纹、旋转 UV、跨区块接缝和缺图回退。 |
| [ ] 04 多附件输出 MRT（地形层已实现：0 号画面 + 共享深度 + 脚本输出，后处理读 terrain:名字；模型、实体未接，待实机） | 已有 WorldPass、RenderTargetAccess、PassState、PostTargets，地形和模型实际 draw 边界 | 允许脚本声明颜色附件布局、格式、清除值、采样与存活阶段。可输出未照明底色、几何或着色法线、材质参数、自发光、光照、材质及对象 ID、速度、有效位。优先单次几何绘制写多路，整数 ID 用整数采样或明确的无损编码。检查设备附件数、draw buffers、尺寸、深度格式与 MSAA。不要让不写附件的原版批次污染数据，按深度和有效位排除被后画物体遮住的旧像素。 |
| [ ] 05 不透明场景边界（已实现：后处理阶段 OPAQUE（编号 10），挂在破坏裂纹批次提交之后、半透明地形之前，旗帜、盾牌、附魔光效都已画完；AFTER_BLOCK_ENTITIES 不够，因为这些批次在它之后才提交；待实机验收水后折射） | LevelRenderer.renderLevel 中最后一次不透明提交与第一批透明绘制之间，核对 BufferSource.endBatch 和层切换 | 提供真正的不透明颜色与深度快照、可插入的照明合成、合成后的透明背景。先验证现有 BLOCK_ENTITIES 是否足够。SOLID 只有地形，TRANSLUCENT 已画完透明层，两者都不能直接代替完整不透明边界。验收实体、箱子在水后可正确折射，透明物体不被二次照明。 |
| [ ] 06 光照原始输入（地形已可用：UV2 方块光 / 天空光、Sampler2 光照纹理、原版雾 uniform 照填；雾和光照的替换开关未做） | LightTexture.updateLightTexture / turnOnLightLayer、地形与实体顶点 UV2、原版图集、FogRenderer 和现有视口事件 | 借用当前光照纹理、方块光与天空光分量、顶点色、环境遮蔽及可获取的面朝向明暗、雾色与范围、相机介质。保留数据来源说明，已烘焙进颜色且无法分离的项明确标记。允许外部材质选择保留或替换原版光照与雾，防止重复计算。 |

**第一批交付门槛**　只启用一个外部测试脚本，令两种共用贴图的方块输出不同材质 ID，显示法线、原始光照和粗糙度，再用外部顶点着色器仅移动草叶。实机验证镂空、遮挡、图集重载、关闭恢复和帧耗。先跑通这条路径，再扩展其他几何类型。

<a id="sec-6"></a>

## 6　第二批 P1　水体、透明层、天空与环境

| 待办 | 原版入口 | 核心需要开放的能力和验收 |
|---|---|---|
| [ ] 07 流体独立选择（Claude 2026-12-16 已实现：流体材质 + 含水方块单独材质 TerrainLayers.waterlogged；terrain_fluid.glsl 用屏幕导数求面朝向、顶 / 侧面、液面高度、流向（原版流体顶点法线一律朝上，单字节放不下这些，所以在片元里求）；terrain_vanilla.glsl 让通道只改水其余照原版，同一面只画一次；待实机） | BlockRenderDispatcher.renderLiquid、LiquidBlockRenderer.tesselate、区块透明层提交 | 在网格构建时保留流体类型、表面高度、流向、顶面与侧面标记、水浸状态。按材质筛选或单独提交，保证同一面只绘制一次。水和玻璃会共用透明层，不能按整层替换。验收水、熔岩、玻璃、含水台阶与流动边界。 |
| [ ] 08 透明深度和混合（已实现：OpaqueDepthSampler 不透明深度拷贝（只在有人声明时拷），地形输出逐目标混合 REPLACE/ALPHA/ADD/MIN/MAX 与清除值、depthWrite 开关；最近透明深度由脚本 MIN 写；粒子 / 天气程序替换未做；待实机） | 透明地形前后、透明实体批次、粒子和天气实际提交处 | 暴露不透明底层深度和可选的最近透明表面深度、分类遮罩。独立深度目标不能污染主深度。开放受控的逐附件混合、深度测试和写入策略，透明排序继续复用原版。多层透明按需扩展，最近一层无法还原全部厚度。验收水上、水下、玻璃后粒子及交叉透明面。 |
| [ ] 09 天空、大气与天气（已实现：SkyState 与 SunDir / MoonDir / CameraMedium uniform；保留 / 替换 / 跳过沿用已有 RenderHooks 天空、云、雨雪、天体通道；模组自带天空渲染器的维度不走这些挂点，effects 报 OTHER；待实机） | 先复用 RenderHooks、SKY / WEATHER、ViewportEvent 和维度渲染回调，缺少时补 renderSky、renderClouds、renderSnowAndRain 的前置替换和收尾 | 分别控制天空底色、天体、云、降水、雾的保留、替换与跳过，允许单独获取太阳和月亮方向、天气过渡、相机所在流体、维度和天空光条件。只在替代资源就绪时跳过原版。验收主世界、下界、末地及其他模组接管时的回退。 |
| [ ] 10 手持物与屏幕边界（已实现：HAND 阶段（编号 11）在 GameRenderer 画手之后、GUI 之前；清深度前按需拷 WorldDepthSampler；FINAL 仍在画手之前，世界抖动、景深不碰手和准星；待实机） | GameRenderer.renderLevel 中 AFTER_LEVEL 到清深度、renderItemInHand 前后，现有 ItemInHandRendererMixin 与 GUI 事件 | 先复用已有手部显隐和姿态。需要独立手部光照或遮罩时补实际绘制作用域，保留世界深度快照和手部自己的投影。世界时域抖动、景深和运动模糊不能误伤准星、物品栏、菜单。 |

<a id="sec-7"></a>

## 7　第三批 P1　实体、运动、阴影与光源

| 待办 | 原版入口 | 核心需要开放的能力和验收 |
|---|---|---|
| [ ] 11 动态几何身份（Claude 2026-12-16 已实现：ObjectLayers / ObjectPasses。主画面 renderEntity 和方块实体 render 调用处包一层缓冲源，NEW_ENTITY 四边形顶点抄进自己的流，每个顶点带对象号、材质（实体 / 方块实体类型或按贴图，贴图优先）、绘制类型序号、种类，NPC 合批和 GLB 显卡蒙皮也跟着记；不透明边界按记录的绘制类型再画一遍，深度只读；待实机） | EntityRenderDispatcher、LivingEntityRenderer、BlockEntityRenderDispatcher、已有 NPC / GLB 批绘制，跟到 MultiBufferSource / RenderType.draw | 提供实体、装备、方块实体、模型部件的可选材质和对象索引。共享批次中按顶点、实例或分批保留归属。不能仅在实体 render 返回前后改全局 uniform，延迟批绘制会串对象。验收同材质多个 NPC、盔甲、发光层、箱子和被遮挡对象。 |
| [ ] 12 真实动态速度（已实现：每个对象按顶点顺序对齐上一帧记录，PrevPosition 顶点属性（相对上一帧相机）+ 有效位；签名（绘制类型序列和每段顶点数）不同、一帧超过 8 格、上一帧没记或 FrameHistory 无效时无效；只在主画面记录；地形通道也绑上一帧矩阵；object_motion.glsl 算左下 UV、当前减上一帧、去抖动的速度；骨骼矩阵不单独存（存的是蒙皮后顶点）；待实机） | 复用 FrameHistory、SceneFrame、GLB 蒙皮 / 实例上传、原版模型部件姿态及地形变形程序 | 保存上一成功主帧对应的对象变换与可选旧骨骼矩阵，外部着色器按当前和上一帧姿态输出逐像素速度及有效位。约定左下 UV、当前减上一帧。投影已含抖动。新生、瞬移、换模型、换 LOD、缺上帧姿态时标无效。副视图和阴影不能推进主历史。验收固定相机下跑动、挥手、草叶运动有独立速度。 |
| [ ] 13 多视图和阴影（Claude 2026-12-16 已实现：RenderViews / ViewPasses，最多 16 个视图、每帧像素预算、深度图集区域、更新频率、可选同一地形程序；深度数组未做；待实机） | 扩展 TerrainViews、ViewReuse、ViewActors、WorldPass.TerrainSource，复用已编译区块和现有动态模型 | 开放受预算约束的多份视图描述、独立视图和投影矩阵、裁剪范围、分辨率、深度数组或图集区域、提交层和更新频率。主视图、阴影与反射复用同一套顶点变形和镂空规则。不能递归调用整套世界渲染或额外加载区块。由外部脚本决定级联分段、光源方向、软阴影和反射算法。 |
| [ ] 14 空间数据与失效通知（已实现：SpatialData / SpatialIndex，setSectionDirty 和区块事件驱动的区段版本、订阅范围增量队列、按版本缓存的占用 / 流体 / 发光 / 光照快照；只给 CPU 数据，GPU 上传归 15；待实机） | 客户端区块加载卸载、区段网格上传、方块和光照更新，复用 EffectBlocks、WorldMask 和地形缓存 | 提供带版本的脏区段、局部占用、流体、发射及光照来源，按订阅范围增量更新。区分未加载和空气。脚本决定体素化、探针、GI、光照传播和阴影失效范围。禁止每帧遍历全世界或为每盏灯重扫所有区块。 |

<a id="sec-8"></a>

## 8　只需引擎资源接口的部分

- [x] 15 通用 GPU 资源（Claude 2026-12-16 第八十批：GpuResources 缓冲纹理 / 3D 纹理 / 纹理数组、局部更新、能力与上限查询，高位纹理单元按名字绑到地形、对象、后处理着色器；计算通道只报能力，跨帧计算仍用 GpuStream；离线 GpuResCheck 通过，待实机）。按设备能力开放只读缓冲、实例数据、纹理数组、3D 纹理、分层目标、局部更新和可选计算通道。复用已有 GpuStream、PostTargets 和计时。保留现有 OpenGL 基线，高阶能力缺失时向脚本报告，禁止强制抬高所有玩家的硬件要求。
- [x] 16 光源与场景数据提交（第八十批：SceneLights 按批提交、并入 GLB 模型发光、可替换裁剪、每帧上传 LightBuffer / LightCount；待实机）。复用已有动态光和模型发光来源，支持脚本批量提交位置、方向、颜色、范围、参数和遮罩。提供可替换的分区与裁剪入口。光型、衰减、分簇算法和合成留在脚本与着色器。
- [x] 17 光影包生命周期（第八十批：ShaderPacks 依赖、顺序、能力、预设、失败回滚、撤下释放与作废历史，本机记启停；选择界面没做；待实机）。复用现有脚本依赖、资源分发、信任、热编译和清理机制。按命名空间管理依赖、预设、能力声明、启停顺序和失败回滚。包切换后释放旧通道、GPU 资源、监听和历史。独立光影包目录和选择界面按实际需要另立任务。
- [x] 补缺（第八十一批，待实机）：计算通道 `GpuCompute`（GL 4.3，图像读写 GpuResources、每帧阶段派发、自动屏障）；粒子 / 天气程序替换 `ParticleLayers`（按类别、`ParticleSheet`）；原版光照开关 `RenderHooks.VANILLA_LIGHT`（光照图填白），雾用现有 `FOG_RANGE`；逐面 / 逐贴图材质 `TerrainLayers.faceMaterial`（原版 `ModelBlockRenderer.putQuadData`、Sodium `bufferQuad`）；动画帧号 `Builder.atlasFrames()`；深度数组 `RenderViews.Builder.array`；多层透明厚度 include `terrain_thickness.glsl`。公共接口不含 GL / Sodium 类型（`TerrainLayers.Format` 去掉了 GL 常量，换成执行层 `TerrainPasses.glFormat`）。硬件光追需要 Vulkan，不在 OpenGL 路径内。

外部脚本负责组合材质、PBR / POM、风场、水波与焦散、大气、云、GI、SSR、TAA、调色及质量策略。公共组件允许继承和组合，参数、材质规则和触发条件不得写死进 Java 核心。

<a id="sec-9"></a>

## 9　每一批都要满足的约束

1. 默认保留原版，地面反射默认关闭。无订阅时不分配额外附件、不复制场景、不额外绘制几何、不重建区块。优先提供按需只读输入，脚本不持有原始 GL 句柄。
2. 每个视图有独立作用域。资源必须声明读写顺序、尺寸、格式、有效性、所有者和释放点。同一纹理不可同时采样和写入。异常退出也恢复帧缓冲、draw/read buffers、视口、颜色掩码、深度、混合、裁剪、纹理单元、程序、投影与引擎状态缓存。
3. 先核对设备、当前目标、第三方光影和区块渲染器。无法安全接管时仅跳过相关能力并提供原因。资源缺失、编译失败、显存不足不能留下黑屏或不可见地形。不要另写第三方兼容层。
4. 新附件要纳入显存和 GPU 计时。现有 128 MiB 是命名后处理目标共享上限，4K 的 FINAL 时域颜色和深度历史已约 126.56 MiB。明确新增资源预算，优先复用、压缩、降分辨率和按末次读取回收。不要靠提高上限掩盖成本。
5. 每批提交可独立关闭的外部验收脚本，记录改动路径、脚本 API、依赖与撤销方式。跑 compileJava、compileGameScriptsJava、inheritCheck、clientSyncCheck 和相关离屏回归。实机分别测关闭、单开、全开，记录设备、分辨率、视距、平均与高分位帧时间、GPU 通道耗时、显存、draw 与复制次数。覆盖窗口缩放、暂停、F5、重载、切维度、卸载和异常回退。没有实测的项目保留待验状态。
