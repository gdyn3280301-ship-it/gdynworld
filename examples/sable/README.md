# 场景物品、挂点与装配

## 持续挖掘和自动操作

斜板样例在生存模式长按左键挖掘，松开、换手中工具、目标变化、超距或被遮住会取消。覆盖 `SceneObject.miningMaterial(key)` 返回参照方块的状态即可启用，样例采用橡木板，斧子较快。进度由服务端逐刻计算，客户端约每 5 刻续报一次，丢失续报后超时取消。完成时消耗工具耐久，调用场景破坏与掉落流程。未启用时仍按近战伤害处理。创造模式单击拆除。裂纹是场景脚本绘制的三档反馈。这里不会挖掉参照方块，也不会调用原版方块战利品表。

创造模式用 `/lordera give @s demo:stack_engine` 拿发动机。右键自己蓝色斜板或金色顶板的顶面，自动对齐该部件的 2 号接口，随父件一起移动。已占用、碰撞或接口不匹配会拒绝。生存模式安装成功才扣 1 个。它是可拆的装配件，尚无推力模拟。

服务端脚本可以用玩家或 NeoForge FakePlayer 调用以下独立示例。每次只执行所需的一种操作。先设置执行者所在维度、位置、朝向、手持物和权限。使用 `SceneObjects.in(level)` 获取本维度已加载的场景，卸载后不要缓存其引用。

```java
var host = SceneObjects.in(level);
var hand = InteractionHand.MAIN_HAND;
var result = host.use(actor, hand); // 按视线，对最近场景件或原版方块右键
// 按 ID 指定一块金色顶板的局部顶面中心，单位为格
var targeted = host.useAt(actor, hand, sceneId, "pad1", new Vec3(0, .15, 0));
// 点原版方块或 Sable 方块的顶面中心，偏移从方块中心算起
var clicked = host.useOn(actor, hand, anchor, new Vec3(0, .5, 0));
```

自动搭建时分步执行。首次创建 Sable 子空间并放置石头后，本次测试同一刻续放红石返回 `BLOCKED`，隔 2 刻后 `useOn` 和 `use` 均成功。建议让控制器等新方块可被射线选中再续建，做有限次重试，每次重新核对目标、手持物和上一步结果。接口不会在后台重复扣物品。

`useAt` 和 `useOn` 不转动执行者。它们从眼睛发射射线，指定点必须位于可见表面。台阶、按钮等请传真实可点击点。朝向敏感的方块仍读取执行者的朝向。返回 `USED`、`MISS` 或 `BLOCKED`。遇到遮挡不会穿过前景，也不会自动点击替代目标。实体会遮挡射线，此入口不模拟实体交互或空手挥舞。对原版方块直接调用服务端 `gameMode.useItemOn`，自动操作不伪造客户端预测和本地声音。对场景件，BlockItem 交给 `placeBlock`，其他物品交给 `usePart`，默认转发给 `interact`。注册新组件时可参考 `StackEngine` 和 `StackTool.Rig.usePart`，姿态对齐、占用和编号校验复用 `SceneAssembly.attach`。仅服务端脚本调用这些自动接口，客户端不能提交任意坐标。

## 编号连接器

`new SceneAssembly.Socket("left", "stud", 2, offset, outward, up)` 中的 2 是连接编号。同一部件可以有多个名字不同的 2 号口。只有类型和编号都相同才可装配，省略编号为 0，0 也只接 0。用 `socket.matches(plug)` 过滤预览，`align` 算姿态，`attach` 确认空闲并占用两端，拆件释放。样例 `AssemblyTool` 水平四面用 2，上下用 5。连接后是随父件运动的刚性拼装，不产生铰链、电力或信号。需要强制接头的组件只开放 `attach` 入口，别为它注册自由放置操作。

## 斜坡叠放样板

在创造模式输入 `/lordera give @s demo:stack_tool`，主手拿斜坡装配器。选上方至少留七格、周围空旷的实心方块，站在旁边右键顶面。它只是定位参考，脚本不会收集原有建筑。可选世界方块或已有 Sable 船上的方块。每个玩家每个维度限一个平台。

**直接放方块**　装有 Sable 时，主手或副手拿方块，对准蓝色斜面的 3×2 格或金色顶板的一格，浅绿色边线标出落点。生存和创造均可放置。脚本只确定落在哪一面、哪一格。服务端复核后把命中格和点击位置回给客户端，客户端确认子空间、手持物与距离后用原版 useItemOn 发起一次放置，由游戏预测、播放声音并交由服务器确认。等待上限为 20 刻，换物品或换世界会取消。火把、红石粉、半砖、容器等遵循各自的放置条件。无需先垫石头。对已放好的真方块可继续原版搭建。没有 Sable 时保留场景件叠放。

每个可建面首次使用时新建独立子空间，内部用一层薄的 `demo:deck_support` 为需要支撑的方块提供上表面。拆平台时仅清除属于这个子空间的临时支撑，失去支撑的火把等按原版更新。普通方块和容器交回 Sable。不要手动放置内部支撑。样板仍保守地按一格空间做避让，不能保证所有模组的特殊放置逻辑都可用。

**自由叠放**　主手装配器、副手木棍，右键蓝色顶面或金色顶板。新顶板以准星命中点为底面中心，跟随父件转动，不吸附方块格。同一面可放多个，试着点蓝板中心左右各约 0.65 格。再拿方块点两个顶板，各有自己的建造格。中心落在面内即可，边缘允许悬挑。松开副手木棍恢复下面的装配流程。

**脚本声明**　在 `StackParts` 中用 `piece(...).buildOn("grid", new Vec3(0,.15,0), 1, 1)` 声明一个可建顶面。参数依次是命名面、第一格底面中心、沿局部 X 和 Z 的格数，每轴 1 到 8。局部 +Y 朝外，可旋转整个节点。每个部件实例独立绑定一个面，嵌套层级不限于根节点。没有声明的部件不创建子空间。新脚本可复用 `SceneObject.buildable(true)`、`placeBlock`、`BuildSurface` 以及 `intersectsPart`，参考 `StackTool.Rig` 的跟随与清理。

`tree.placeFree(parent.key, hit.surface(), template, uniqueKey, hit.localPoint(), localRotation, allowed)` 接受父坐标系的连续偏移和四元数。回调检查候选世界姿态。独占的命名面继续用 `place`。装配器按子碰撞盒检查干涉，真方块按整格定向盒保守判定。服务器也检查受管子空间内的原版续建和多格放置，逐个核对其他子空间的邻近格。此检查针对放置时刻，不覆盖活塞推移、命令改方块、绕开放置事件的模组或独立平台之后互相撞上。按住左键挖红石后，要松开再点才能拆下层场景件。

**装配器模式**

1. 右键蓝色旋转平台的上面，底座贴着坡面生成。靠边会向内收，保证底座完整落在平台内。
2. 右键两条青色侧轨之间的暗色槽底，橙色插芯自动居中。再右键橙色顶面，叠一块转过小角度的金色顶板。工具高亮命中的子面，橙红侧面不能放。
3. 右键金色顶板，开启 Sable 物理时会在一个全新的倾斜子空间生成红石块、灯、木桶。换空手打开桶，或拿方块对准实体方块的面按原版方式续建。没有 Sable 时有提示，场景层照常工作。
4. 潜行右键任意场景件，连同它上面的场景件一起拆除。可以从侧面点底座或平台。**真方块和库存会保留，失去支撑后由 Sable 自由模拟**。建议先清空测试区域，避免落物。移除支撑方块、脚本重载或卸载场景同样会解绑。

### 默认交互与断离

普通网格柱子、墙体等保留原版方块的挖掘、复制、选框和碰撞，需要单独存数据或绘制时再用方块实体。以下能力仅供需要任意姿态、随动或局部脱离的场景件。

- 生成时副手拿羽毛，平台右侧会带机翼和发动机。瞄准银灰色机翼本身，避免击中橙色发动机。副手拿石头可冻结平台相对支撑的动画，供测试耐久。两种模式都不会把副手或既有方块转换成载体。
- 平时准星对准部件会描边。左键创造直接拆，生存按住逐渐挖掘，裂纹分三级。生存挖掉部件并开启方块掉落时掉一件模板物品。中键创造选取模板，生存只切换背包里已有的同类物品。发动机对应发动机物品，其余样板部件共用斜坡装配器作模板。原有潜行右键是维护操作，不产掉落。
- 在 `SceneObject.build` 中分别调用 `selectable(true)`、`breakable(10)`、`pickable("demo:stack_tool")`。默认关闭，传 false、0、null 分别关闭。可覆盖 `durability(key)`、`templateItem(key)`。服务端按视线复核，客户端没有指定掉落、攻击力或物品 ID 的权限。
- 覆盖 `onImpact(SceneImpacts.Hit hit)` 接收打击类型、直接来源、责任实体（可空）、部件键、世界及部件局部命中点、世界方向和强度。强度是脚本数值，无物理单位。按部件耐久触发 `onBroken`，默认关闭整件，样板按支撑树截取子树，保留相对布局和上一刻的位移、旋转增量，加少量冲击后抛落。碎块撞地消散或最多保留 180 刻，无地形写入。
- 动态碰撞体直接参与原版箭和使用 ProjectileUtil 的投射物射线检查。命中后继续原版碰撞事件，脚本通过 `targets` 提交碰撞体 ID、部件对应的子盒起始下标及局部姿态，接收部件伤害。旋转扫掠按最多 2° 一段近似，擦边可能有误差。爆炸按部件最近盒面、方块遮挡及距离处理，不改变原版爆炸对世界的行为。实机勿在建筑附近引爆。

### 扩展示例

- `SceneAssembly.place` 以命名面为占用位，接受父局部偏移（格）、四元数以及世界姿态校验。每个名字限一个连接。拆除用 `removeBranch`，根节点直接关闭整个场景。选面由 `PartRay.Region` 决定，`StackParts` 单独定义物理盒。外观可替换成 GLB，当前用 `StackView` 给选面着色。
- 仅编辑时重建组合碰撞体，普通移动用 `SceneStream.follow` 共享客户端碰撞插值。静态放置校验包含世界方块、活物和本样板的组合盒。`Colliders.overlaps` 只比较两个 OBB 的内部，允许共面接触。
- `MovingSpaces.newGrid` 只在服务端主线程调用。第一个方块底面中心是原点。脚本决定何时创建，保存同一份 Grid，向空格写入用 `put`，每刻更新世界位置和方向用 `follow`，失效后 `close`。它不转换现有方块。当前以每刻校准位姿的方式绑定，并非受力约束。
- 样板限定这四层和一种演示方块组合。场景树没有跨存档持久化。没有对续建方块做全程扫掠，也不保证高速、跨区块卸载或 Sable 拆分船体后仍绑定。仅用于测试，勿在建筑附近测试自由落物。


## 先试三槽锁

创造模式执行 `/lordera give @s demo:lock_tool`。主手拿三槽锁调试器，站在开阔处，右键一个实心方块的顶面。建议先在自己脚下高一格的方块上放置，退后约两格，正对锁的正面。工具只读取支撑方块，不移动、替换或物理化它。

1. 把准星对准任一滑槽，青色角标和亮起的滑块表示悬停。按住使用键，金色框表示当前拖动目标。沿槽上下移动视角，松开后卡到最近一档。按下时保留手指和滑块之间的偏移，想走完全部行程时从滑块本身开始拖。
2. 五档从下向上数，左、中、右分别对齐第 2、4、3 档的金色刻度，锁梁会弹起。移动任意滑块到其他档位可重新上锁。多人可同时操作不同滑槽。
3. 换掉工具会取消拖动。移除时先松开使用键，再由创建者潜行右键锁面。每个玩家每维度最多一把，五分钟未操作或支撑卸载后清理。无存档，支持无 Sable 环境。

开发包包含 [四个模型](assets/models)，可运行 `python examples/sable/generate_lock.py` 重新生成。手动安装要合并 assets、server_scripts、client_scripts 和语言文件里的键，另复制下方浮球示例所需的 survey_orb.glb。核心变更后完整重启。

## 脚本选中框

在客户端脚本的 init 中注册，热重载和卸载时在 close 中关闭返回的句柄。仅需要瞄准反馈时可以只写一条绑定，参数为脚本物品 ID 和渲染函数。它只画本地反馈，不发送拖动事件。

```java
private AutoCloseable highlight;
@Override public void init() {
    highlight = SceneInput.highlight("mypack:scanner",
        s -> s.fill(0x302fcccc).corners(.22, 0xff79ffeb).marker(.008, 0xffffffff));
}
@Override public void close() {
    if (highlight != null) try { highlight.close(); }
    catch (Exception ex) { throw new IllegalStateException(ex); }
}
```

[SceneOutline](client_scripts/demo/SceneOutline.java) 对同一目标复用局部轮廓。颜色用 ARGB。绘制使用深度测试，随零件和移动平台姿态更新。选区轮廓取自脚本形状，不对整张 GLB 做后处理描边。

| 调用 | 效果 |
|---|---|
| `outline(color)` | 当前面外轮廓。同名面片共用且端点相同的边会被消掉 |
| `corners(.2, color)` | 每条边的两端各画 20% 长度 |
| `fill(color)` | 当前面着色，建议使用半透明色 |
| `bounds(color)` | 绘制整个选区的局部包围盒，随节点旋转 |
| `marker(.01, color)` | 在局部命中点画半径为 .01 格的标记 |
| `hit()`、`world(point)` | 获取命中信息，将部件局部点转到当前世界位置 |

需要主动交互时使用 `SceneInput.bind(toolId, listener)`，同一工具只注册一次。在 listener 的 enter、leave、hover 中处理目标切换和本地反馈，用 paint(selection, captured) 区分悬停和拖动样式。只在有名字的自定义面上请求拖动。具体实现见 [LockView](client_scripts/demo/LockView.java)。自定义几何也可直接调用 WorldDraw.line 和 WorldDraw.quad。

## 服务端控件

重写 SceneObject.press(player, hit)，检查手持物品、玩家权限和目标名称。返回 null 拒绝操作；接受时创建独立的 ScenePointer.Drag。move(local) 拿到准星在按下位置所在局部平面的投影，可越出原轮廓。release 提交结果，cancel 恢复初值。ScenePointer.Slider 计算保持抓取偏移的 0 到 1 进度，ScenePointer.Dial 用局部中心、轴和初始弧度计算连续转角。服务端每刻更新，客户端只发按下、保持、松开、取消。详见 [LockTool](server_scripts/demo/LockTool.java) 和 [ScenePointer](server_scripts/demo/ScenePointer.java)。

## 先试装配工具

开发实例已同步脚本。手动安装时请合并 server_scripts、client_scripts 和 lang 下的语言键，不要覆盖原有语言文件。使用带有新版 MovingSpaces 的客户端和服务端。核心变更后需要完整重启。

1. 创造模式运行 `/lordera give @s demo:assembly_tool`，主手拿场景装配器。无需安装 Sable。
2. 右键开阔处的实心方块顶面，创建一个浮球模块。已有方块只提供参考坐标。工具不会收集、移动或物理化世界里的方块。
3. 对准模块的六个面之一，青色标记表示对接方向，右键加装同款模块。预览仅指示方向，最终由服务器检查占用、遮挡及碰撞。潜行右键拆末端，最后可拆底座。
4. 每人每维度最多一个临时装配，最多 63 件外加一个参照节点。只能编辑自己的装配。五分钟未成功编辑、支撑方块消失、所在区块卸载或管理脚本卸下时清理。无存档，无耗材，无物理破坏，不为模块添加实体碰撞。

## 给脚本作者

[SceneAssembly](server_scripts/demo/SceneAssembly.java) 是独立脚本库，可从任意服务端脚本导入。共享 Template 只存定义，端口占用、父子和姿态按实例独立。以下片段在 SceneObject.build 中使用，frame 是普通根节点或 stream.anchor 返回的参照节点。

```java
var mount = new SceneAssembly.Socket("top", "rail", new Vec3(0,.25,0),
        new Vec3(0,1,0), new Vec3(0,0,1));
var plug = new SceneAssembly.Socket("foot", "rail", new Vec3(0,-.25,0),
        new Vec3(0,-1,0), new Vec3(0,0,1));
var socket = new SceneAssembly.Socket("light", "fx", new Vec3(.1,.2,0),
        new Vec3(0,0,1), new Vec3(0,1,0));
var look = new SceneStream.PartSpec("orb", null);
var base = new SceneAssembly.Template("demo:base", look, List.of(mount));
var lamp = new SceneAssembly.Template("demo:lamp", look, List.of(plug,socket));
var rig = new SceneAssembly(stream, frame, base, Vec3.ZERO, new Quaterniond());
var installed = rig.attach("base", "top", lamp, "foot", "lamp_1", 0,
        pose -> level.getWorldBorder().isWithinBounds(BlockPos.containing(pose.worldPosition())));
var pose = new SpatialNode();
if (installed != null && rig.sample("lamp_1", "light", pose)) {
    Vec3 center = pose.worldPosition();
    Vec3 forward = pose.toWorld(new Vec3(0,0,1)).subtract(center);
}
```

* Socket 的参数依次为名称、兼容类型、局部偏移、外法向和切向上方。采样结果的 +Z 向外，+Y 向上。每刻复用独立的 pose 输出节点，采样不占端口。偏移单位为格。带交互的 PartSpec 请传局部 PartRay.Region。
* align 只计算候选姿态。attach 对齐相反法线，最后的整数为绕接口转多少个直角。检查回调接收候选世界姿态，应只读；返回 false 会取消安装。占用、类型、容量等不满足时返回 null。脚本负责权限和适合模型的碰撞检查。
* find、parent、child、free、leaf 可查连接；removeLeaf 只拆末端。实例 key 在同一装配内唯一，不能用同步槽位当作身份。模板和视觉资源可跨实例共享，状态和句柄按实例管理。
* 客户端可在 ClientScript.init 中用 `RigidSceneView.register("mypack:lamp", (draw, scene, key, point, rotation) -> draw.glb(model,point,rotation))` 注册外观，服务端 PartSpec 使用同一个视觉 ID。在 close 内关闭返回的 AutoCloseable。旋转是借用值，跨帧保存前需复制。无需修改引擎或服务端的物理代码。
* [移动空间接口](../../docs/MOVING-SPACES.md) 负责普通方块和 Sable 参照系。参考 [Godot 场景实例化](https://docs.godotengine.org/en/3.1/getting_started/step_by_step/instancing.html) 和 [Unreal 静态网格挂点](https://dev.epicgames.com/documentation/en-us/unreal-engine/using-sockets-with-static-meshes-in-unreal-engine)。

## Sable 物理示例

把本例的 server_scripts 和 client_scripts 合并到 `gdynworld/packs/local/`，并把 [现有浮球模型](../glb-tool/assets/models/survey_orb.glb) 放进该包的 `assets/models/`。其他包名需要同步修改客户端模型路径的 local 前缀。重载或重连后在开阔地带主手拿木棍，从站立切换到潜行。

两个浮球一起飞出，粒子标记实际质心。第 12 刻解除连接并对第二个盒子施加一次局部冲量，第 100 刻清理。再次触发需要松开潜行，等待上一对回收。移除示例脚本并重载即可停用。

双手各拿一根木棍，在开阔处潜行可放出一个练习球。它会受重力下落，30 秒后回收。松开潜行，瞄准可达范围内的球，再按潜行即可击球。瞄准空处再次双持触发会换一个练习球。球使用盒形碰撞体。

## 场景物品

[SceneObject](server_scripts/demo/SceneObject.java) 是外部脚本里的临时场景物品。一个物品有一个 UUID，可以由多个部件组成。两个浮球在第 12 刻分开后仍属于同一个物品。如果两件东西需要分别回收，就分别生成两个实例。

* [SceneObjects](server_scripts/demo/SceneObjects.java) 由维度脚本驱动。在服务端主线程通过 `SceneObjects.in(level)` 取当前维度的管理器，未启用时返回 null。调用 `objects.spawn(new Pair(level, point, forward))` 生成示例物品，保存返回值的 `id()`。用 `objects.find(id)` 查找，找不到返回 null。实例的 `close()` 可重复调用。
* 自定义物品继承 SceneObject，在 `build(owner)` 中组装节点。需要物理时用 `track(RigidBodies.box(owner, ...))` 和 `track(RigidBodies.fix(owner, ...))` 登记本件物品的资源，构建失败也会逆序释放。在 `step(age)` 更新姿态，age 从 1 开始，返回 false 即回收。更新过程中生成的新实例在下一次维度更新时开始执行。
* 玩家脚本只记录最近触发的 UUID。离线或换维度不会主动删除原物品，重新登录也不会恢复这个触发记录。物品受区块和物理后端生命周期限制，维度管理脚本卸下时统一清理。单独替换触发脚本时，已有实例可继续按原逻辑运行到期。没有跨重启存档、背包拾取或 NPC 行为。

脚本字段请保存 UUID。运行时会把声明了 `close()` 的脚本类型识别为固定组件，声明一个初始值为 null 的 `SceneObject` 字段会导致宿主挂载失败。方法内可以直接用局部变量持有实例。

## 场景层级与显示

* [RigidPair](server_scripts/demo/RigidPair.java) 将物理连接与外观层级分别创建。根节点 follow 读取刚体姿态。固定子件只在创建时跟随第二个盒子一次，之后从父级合成。拆开时先 reparent(null,true) 保留世界姿态，再解除物理约束并分别跟随。
* SpatialNode 支持任意层级的局部平移、四元数旋转、toLocal、toWorld 和重新挂接。位置单位为格，缩放只在 ScriptModel 上配置。节点不会替你创建碰撞盒。
* 每个场景物品持有一个 [SceneStream](server_scripts/demo/SceneStream.java)，共用同一个 UUID。每组最多 64 个节点，同步编号仅在当前布局内有效。每刻更新节点后由 SceneObject 调用一次 publish。每两刻最多发一个增量，父级运动不重发固定子件。拓扑变化及每 20 刻发送完整布局。只发给第一节点 96 格内的同维度玩家，远距离分离的部件应独立分组。
* [RigidSceneView](client_scripts/demo/RigidSceneView.java) 按视觉键选择模型，使用 WorldDraw.glb 绘制。每组在客户端用两刻插值平滑位置与旋转，可能略落后于粒子。缺少首包或布局版本不符时等下次完整布局。45 刻无更新、换世界、关闭脚本或收到移除事件后清除。单客户端最多保留 256 组。

## 服务端脚本接口

### 旋转关节

下面的 hinge 用于替代固定连接。pivot 是世界轴心，axis 是世界轴向，以创建时的相对朝向为 0°。伺服器控制目标角，关节连接的两个动态盒体都会受到反作用力。

```java
var hinge = RigidBodies.hinge(this, a, b, pivot, new Vec3(0, 1, 0));
hinge.limits(-30, 30);
hinge.servo(20, 120, 16, 25);
```

参数依次为目标角度、刚度、阻尼和最大扭矩。再次调用 servo 可以改变目标，close 释放关节。各自运动的部件需要分别 follow 对应刚体，不能只同步父节点。

### 交互选区

示例使用同一个 SceneStream.PartSpec 创建 primary 和 secondary。一个场景里的部件键必须唯一，避免拿模型路径或数组编号区分相同外形的实例。选区跟着节点旋转，可使用局部盒或一组命名三角形、四边形，不影响物理碰撞。详见[一把锁上的三条滑槽](../../docs/SCENE-INTERACTION.md)，包含选区定义、读取槽内进度和输入分发设计。

主手拿木棍时，客户端用淡绿色小框预览。持棒并有活动示例的玩家每四刻收到服务端命中粒子。触发操作时 SceneObjects.interact 重新计算可达范围和遮挡，由同维度全部场景物品共用一条射线，只有最近部件收到 interact(player, hit)。默认拒绝且不会穿透。模板自行判断权限，本例允许其他玩家击球。冲量按命中点施加，偏心击球会产生旋转。客户端插值可能让预览略有偏差。示例保留原版点击行为。拾取与放回见 [设计草案](../../docs/COMPONENT-PICKUP.md)。

```java
var ray = PartRay.look(player, 1);
stream.query(ray);
var hit = ray.hit();
if (hit != null) {
    var partKey = hit.key();
    var pointOnPart = hit.localPoint();
    var face = hit.face();
    var outward = hit.worldNormal();
}
```

### 判断玩家瞄准的面

服务端脚本可主动查询当前玩家瞄准的部件，无需点击。已有 `SceneObject.interact(player, hit)` 回调时直接读传入的 hit，避免二次射线查询。

```java
var scenes = SceneObjects.in(player.serverLevel());
var hit = scenes == null ? null : scenes.aim(player);
if (hit != null && hit.scene().equals(id()) && hit.face() != null) {
    // 在 SceneObject 内，只处理本物品朝上的局部面。
    if (hit.face() == net.minecraft.core.Direction.UP) {
        var port = hit.face().getName(); // "up"
        var outside = hit.point().add(hit.worldNormal().scale(.02));
    }
}
```

`face()` 是部件局部盒的入射面。EAST、WEST、UP、DOWN、SOUTH、NORTH 分别对应 +X、−X、+Y、−Y、+Z、−Z。自定义面用 `surface()` 读取名字，用 `u()`、`v()` 读取面内位置。零件随平台旋转时，名字不变，`worldNormal()` 跟着旋转。未命中时 aim 返回 null。眼睛在盒内时仍遮挡后面的零件，inside 为 true、face 为空、worldNormal 为零，不能据此选择拼接面。

跨场景查询时，在同一维度对同一条 ray 依次提交所有候选组，最后再取 hit。未命中返回 null。自定义线段可用 new PartRay(start,end)，它只检查传入的选区，不自动判断原版遮挡。

### 固定连接

```java
if (!RigidBodies.available(level)) return;
var half = new Vec3(.25, .25, .25);
var a = RigidBodies.box(this, level, origin, half, 2);
var b = RigidBodies.box(this, level, origin.add(1, 0, 0), half, 2);
var link = RigidBodies.fix(this, a, b);
a.impulse(new Vec3(4, 0, 0));
```

* 在服务器主线程调用。第一个参数为拥有资源的 ScriptBase 实例。公共工具类可接收调用者传入的宿主。盒体和连接自动登记到该实例，脚本卸下会回收，也可提前调用 close()。无需重复 own()。
* center 用世界坐标，halfExtents 指三个半尺寸，每轴大于 0 且至多 64 格。这是项目对临时盒体的开销限制。可在质量参数后附加 Quaterniondc 设置初始朝向。不要直接传子空间存储坐标，可先用 MovingSpaces.worldPosition 投影。
* impulse 接收局部冲量。impulseAt 的第一参数是相对质心的局部位置，第二参数为局部冲量。单次冲量不乘时间，持续力须先乘实际作用秒数。普通游戏刻为 0.05 秒。
* position() 和 orientation(dest) 读取最近一次维度刻结束时采样的世界姿态。velocity() 向物理后端读取线速度。每次操作前检查 active()，卸载区块不会保留临时盒体。
* fix 保留同维度两个盒体当前的相对位置与旋转。关闭连接只拆分，关闭任一盒体也会断开连接。连接初始时避免两个盒体互相穿透。
* 盒体本身没有 MC 实体、玩家交互和存档。示例的视觉同步由脚本通过 ScriptEvents 完成。不要将同一对象同时交给原版实体运动与 Rapier 积分。

见 [开发环境与隔离测试](../../docs/SABLE-API-AUDIT.md)。
