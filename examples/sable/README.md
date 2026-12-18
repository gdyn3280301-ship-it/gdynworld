# 场景物品、挂点与装配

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
