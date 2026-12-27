# 核心封口五批跟踪

基线为工作区 0.5.8。下面分别列出已有能力、本轮改动及待验收范围。代码没有编译或跑游戏，不把设计目标或旧版本实测数字作为本轮成绩。方块、容器、世界和 UI 等通用钩子另见 [薄钩子说明](CORE-HOOKS-QUICKSTART.md)。

## 1　脚本开发框架

带返回值的协程、嵌套调用、事件和条件等待、并行等待、超时、取消和启动缓存见 [协程快速入门](COROUTINES-QUICKSTART.md)。状态机由 CoTransform 处理。

```java
@Coroutine int prepare() {
    Co.sleep(5);
    return 17;
}

@Coroutine void run() {
    CoScope group = Co.own(Coroutines.scope(level));
    Task<Integer> work = group.async("prepare", this::prepare);
    int result = Co.await(work);
}
```

以上假设脚本持有 ServerLevel 字段 level。命名 async 同名替换，once 返回仍在执行的旧任务。组支持 active、cancel、pause、resume、close。暂停期间禁止新启动，独立暂停的子任务在父任务恢复后保持暂停。客户端定时器按截止刻和登记次序排序。类型化任务和带临时资源的任务有迁移限制，不能假设所有任务都可以跨版本继续。

Cell.batch 支持嵌套，写后可读，最外层结束时才把净变化交给刻末通知。异常不会回滚数值。加载器按逻辑脚本库标识归属，后台副本沿用相同标识。活动类由当前库持有，跨代委托表使用弱引用。需要验收无关类静态状态保留、旧代回收、失败回退和跨包继承。包导出和资源依赖沿用已有检查，未完成全部组合的验证。

## 2　物理引擎

- 已有 Bodies.ray、touching、sweep。本轮新增 `shape.nearest(pose, worldPoint)`，返回凸实体部件下标、世界坐标和距离。内部距离为零，空形状返回 null。非凸开放三角网格不在该查询范围。
- `own(Bodies.CONTACT.on(c -> ...))` 接收内置求解器正法向负载的 BEGIN、STAY、END。工作线程只收数值，主线程按刚体对合并。地形归入 other 为 null 的一对，法线从 body 指向 other。冲量按子步累计，单位 N·s，点取代表接触，局部点以格计。END 沿用最后的点，冲量为零。休眠、冻结或无正冲量可能结束负载。轮胎射线、软体和生物代理不在本事件范围。无订阅时不扫描接触行。
- 薄片 CCD 允许穿入量随薄度缩小，仍有采样上限。关节预热冲量随马达和弹簧预算收紧，限位改变时清除对应旧冲量。需要验证高速旋转薄件、极端质量比、马达反转和断裂。
- BodySync 只在有变化时构造位姿数组。方块片保留追踪集合，有离开者时才重建。驾驶预测开启时，联网稳定输入会按半程延迟最多提前 0.75 刻，保留抖动缓冲，所有组件共用时钟。沿用有限外推，不做完整驾驶输入回放。切换世界清除计时与预测状态。客户端 MCP 的 lordera_runtime 返回 bodyTimeline，可核对播放延迟、外推数量、驾驶提前量和最大修正距离。
- 服务端脚本可用 `BodyHistory.track(this, body, 10)` 保留十个服务端刻的碰撞形状和姿态，范围 1 至 40 刻。`history.ray(serverTick, from, to)` 用绝对服务端刻和世界坐标线段查询，命中返回当时的盒编号、世界点、法线和局部点。调用方校验延迟窗口、距离、遮挡和权限。只读历史，不回滚世界，换维度后需重新登记。
- 服务端脚本用 `PhysicsDebug.watch(this, player, body)` 指定观察者，返回可关闭的订阅。自动随脚本卸载、目标消失或玩家离开维度结束。96 格内每两刻更新，客户端缓存最多八刻。青色为部件定向包围盒，黄色为质心，绿色为速度，紫色为关节，蓝色为力，橙色为接触冲量。弧面和凸包只画包围盒。每个目标最多 96 条向量线，客户端总计最多 512 个盒。

### 物理化方块穿越维度

服务端脚本持有两个真实维度的 ServerLevel 和门中心坐标，中心以格计。两门分别朝 +Z 和 +X，物体沿 -Z 进入会沿 +X 出来。

```java
var up = new Vec3(0, 1, 0);
var entrance = Portals.open(source, start, new Vec3(0, 0, 1), up, 4, 4);
var exit = Portals.open(destination, end, new Vec3(1, 0, 0), up, 4, 4);
if (entrance != null) own(entrance::close);
if (exit != null) own(exit::close);
if (entrance != null && exit != null) entrance.link(exit);
own(Bodies.TRANSFERRED.on(event -> {
    if (event.portal()) {
        for (var member : event.members()) {
            // 按 member.id() 更新脚本中保存的句柄
        }
    }
}));
```

- 使用内置物理后端。重心从正面穿过门的实际轮廓时，按同维度 Way.rigid 变换整组姿态、线速度、角速度和关节。保持尺寸，保留 UUID。重新分配目标维度的内部方块区，沿用方块实体、计划刻、局部零件和脚本存档。目标区块暂未运行时冻结整组，等区块可模拟后唤醒。门自身随脚本重建。
- 跨维支持单个脚本拥有的临时刚体，以及全部成员均 keep 的持久化关节组。独立调用 `Bodies.transfer(root, destination, at)` 仅用于持久组，按根原点平移，保持原方向。原句柄关闭，临时监听器和射线轮需要在目标重新挂载。旧存档无法解析的关节和软体记录留到下一次保存。
- 有乘客、连接世界锚点、混合临时关节、正在同维度半穿门或没有重建脚本的运行时车轮时拒绝交接。调用方预留出口净空。未提供跨维视窗、乘客过门和两个求解器间的半身受力。两个维度独立落盘，异常断电下没有跨存档事务保证。未改原版下界门。
- Gemini 在隔离测试世界运行 ClosureTest.dimensionDoor 和 historicalRay。另验双向穿门、非矩形门外擦过、旋转中的多关节载体、箱子物品与红石计划刻、目标区块未加载、关服重进、拒绝迁移场景和原有同维度 PortalTest。核对源端无残留、目标无重复和单次回调。

## 3　底层优化

TargetWatch 每维度每刻默认最多发起 24 次自动寻敌，超额按排队顺序预留后续机会。设 targetSearchBudget 为 0 可对照。只限制自动寻敌，脚本直接查询不受影响。过时异步结果按登记代次丢弃。策略反射缓存使用 ClassValue。

RestMeshes 只遍历待处理单元，沿用原有每帧时间预算，清理已删除片段的零缓冲限制为 64 KiB。待 Gemini 对照 NPC 混战尖峰、BenchTest 服务端常驻开销、休眠聚合和光照刷新。Hi-Z、GPU 上传、区块生命周期和后台调度仍需最新采样，不能由源码推导耗时。

## 4　渲染框架

```java
own(RenderHooks.stage(RenderLevelStageEvent.Stage.AFTER_ENTITIES,
    RenderHooks.ViewKind.MAIN, frame -> draw(frame.event(), frame.camera())));
```

从客户端脚本登记，事件与矩阵仅回调期间有效。MAIN、PORTAL、SHADOW 分开订阅。当前入口依赖上游派发 NeoForge 渲染阶段，外部光影不保证派发阴影阶段。可查询 externalShaders、clipOrigin 和 clipNormal。引擎恢复 PoseStack，脚本自行恢复改动的 GL 状态。沿用 GpuResources、SceneFrame、RenderViews、世界 UI、GLB 和既有材质接口。Sodium、Iris、嵌套视图、资源重载和不同渲染路径的法线及运动矢量可用性待验收。

## 5　开发工具

JDK 21 从项目根目录运行 `java tools/ApiCatalog.java` 可生成 `build/api-catalog/API.md` 和 `symbols.jsonl`。工具只解析 API 源文件，导出声明、注释和行号，供补全工具读取。未做依赖类型解析，也不包含 IDE 插件。

创造附属 MCP 新增三个本机单人世界工具。side 可填 server 或 client，默认 server。limit 默认为 100，上限 500。

| 工具 | 输入与结果 |
|---|---|
| lordera_runtime | 任务 id、parentId、栈、等待刻数、计时器、监听器、已有采样、空位容量、全进程尚存加载器数量。客户端另含 GPU 资源名、来源、字节数和渲染绑定。不会强制 GC |
| lordera_symbols | query 子串搜索已加载脚本的类、字段、方法。返回源码 ID、JVM 描述符、泛型签名及可用行号。按字节码身份缓存，首次请求有解析成本 |
| lordera_reload_preview | source 为完整源码 ID。调用实际加载器的反向依赖和包级访问扩展逻辑。只看当前字节码，不预测尚未编译的新引用或反射字符串 |

运行时对象沿用 lordera_inspect 和 lordera_trace。加载器计数包含尚未发生 GC 的对象，单个快照不能认定泄漏。跨环境一致性仍需独立客户端、专服和单人对照，MCP 本机工具不直接连接专服。

## 交接顺序

1. 编译核心、游戏脚本与创造附属，确认语言和注册资源加载。不要使用玩家存档。
2. 跑新增的 ClosureTest 及已有 CoroutineTest、VanillaEventsTest。检查重载预览与实际受影响 ID 是否一致，连续重载后检查监听器及 GPU 资源。
3. 跑 ShapesTest、CrashTest 和关节、方块空间、存档恢复专项。核对接触方向、局部点、休眠和移除。
4. 串行复测 NpcStressTest、BenchTest、区块飞行与保存。对照默认预算和关闭预算时的峰值及寻敌延迟。分别记录不同渲染组合的 CPU、GPU 和最慢帧。
