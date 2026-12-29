# 场景物品的局部交互

[文档索引](INDEX.md) · 历史任务与停用方案 · 历史

保留锁、滑槽和命名选区的交互案例。旧场景类名不作为当前脚本入口。

相关文档　[物体、零件和方块空间](BLOCK-SPACE-DESIGN.md)

目标是让玩家先看见门上的锁，再单独操作锁上的每条滑槽。整把锁可以共用一个模型、一个物理碰撞体和一份脚本实例。每个选区都有自己的名字和局部坐标。滑块只有在需要独立运动时才需要自己的可动节点。

## 1　现成引擎提供的思路

| 参考 | 采用的设计 |
|---|---|
| [Godot CollisionObject3D](https://docs.godotengine.org/en/stable/classes/class_collisionobject3d.html) | 同一个对象可持有多份形状。输入事件带形状索引，可以查到归属。我们对脚本暴露稳定名称，便于模型重导后继续识别。 |
| [Unreal 简单与复杂碰撞](https://dev.epicgames.com/documentation/unreal-engine/simple-versus-complex-collision-in-unreal-engine) 与 [自定义查询通道](https://dev.epicgames.com/documentation/unreal-engine/add-a-custom-trace-type-to-your-project-in-unreal-engine) | 区分渲染几何、行走时的实体碰撞和准星查询。门可以挡人，锁可以响应操作，装饰铆钉可以忽略选择。 |
| [Three.js Raycaster](https://threejs.org/docs/pages/Raycaster.html) | 射线可返回物体、交点、三角形索引和 UV。对滑槽来说，命中哪条和沿槽走了多远同样重要。 |
| [Unity XR 交互事件](https://docs.unity3d.com/Packages/com.unity.xr.interaction.toolkit@3.0/manual/interactable-events.html) 与 [指针捕获](https://docs.unity3d.com/cn/2023.2/Manual/UIE-capture-the-pointer.html) | 将悬停、选中、激活分开。拖动期间由按下时的控件持续接收事件。指针捕获是从 Unity UI 借用的输入规则。 |
| [Unreal Widget Interaction](https://dev.epicgames.com/documentation/en-us/unreal-engine/umg-widget-interaction-components-in-unreal-engine) | 对屏幕、密码盘等密集控件，世界射线打到一块面后，局部坐标可交给二维界面继续分发。 |

## 2　命名表面

> 示例里的 `SceneObject`、`SceneStream` 和三槽锁已删（2026-12-23）。`PartRay` 还在，下面的代码只说明思路。

在 `SceneObject` 的 build 中创建选区。单位为格，坐标相对锁节点，以下示例的面朝局部 +Z。模型可在另一个节点渲染，空视觉 ID 可单独提供选区。

```java
static PartRay.Surface slot(String id, double x) {
    return new PartRay.Surface(id,
        new Vec3(x, 0, 0), new Vec3(x + .02, 0, 0),
        new Vec3(x + .02, .10, 0), new Vec3(x, .10, 0));
}

var slots = PartRay.Region.surfaces(
    slot("slider_1", 0), slot("slider_2", .04), slot("slider_3", .08));
new SceneStream.PartSpec("", slots).mount(stream, "lock", doorNode);
```

脚本从服务端瞄准结果或已有交互回调中取值。下面只演示识别第二条滑槽与读取位置。

```java
if (hit != null && hit.scene().equals(id()) && "lock".equals(hit.key())
        && "slider_2".equals(hit.surface())) {
    double progress = hit.v();
    int notch = (int)Math.round(progress * 9);
}
```

* 一次命中给出 scene、key、surface、局部交点、世界交点、世界法线和面内 u、v。对四边形，按顶点顺序对应 (0,0)、(1,0)、(1,1)、(0,1)，沿第一和第三个点的对角线拆成两片。三角形对应 (0,0)、(1,0)、(0,1)。这是选区自己的坐标，与模型贴图无关。
* 顶点按轮廓顺序填写，四边形建议使用凸四边形。支持从两面选中，法线按顶点绕序保持同一朝向。需要单向点击时可用视线与外法线点积判断。一个弯曲舱盖可用多个同名小面拼出近似形状，每片独立计算 UV。需要跨片连续的滑槽建议沿固定局部轴投影 localPoint。
* 一个 Region 选用局部盒或一组自定义面。盒面读 face()，自定义面读 surface()。盒子命中的 u、v 为 NaN。射线从盒内开始时 inside() 为真。自定义面即使 face() 为空也不属于盒内。
* 选区外包盒只做快速排除。滑槽间隙不会命中任何滑槽。如果还想点击锁壳，在滑槽后面加独立的 lock_body 面。相同平面同位置的两个目标没有稳定的深度区别，应避免重叠，或在一个面内按坐标二次分发。不能把整把锁的可选盒包在所有小面外面，否则先碰到盒子。
* 当前每个 SceneStream 最多 64 片命名面，每片三个或四个顶点，名称为 1 至 32 个英文字母、数字、下划线、点、斜杠或短横线。定义随完整布局下发，运动只更新节点。服务端需要独立的作者选区，不会自动读取客户端 GLB 的渲染三角形或动画骨骼。

## 3　输入层

三槽锁示例（已删）做过主手工具、悬停、局部平面拖动、按控件互斥、释放、取消、卡位和锁梁反馈。当前使用场景 ID、部件键、表面名和节点实例复核目标。每 5 刻保持一次，30 刻未收到保持则撤销。超出交互距离、射线被挡或无法投影时回退。下列远近模式切换、观察视角、显式布局版本比对和高级物理反馈仍是扩展方向。

以玩家抓住第二条槽的滑块为例。

1. **悬停**。客户端逐帧找出最近目标，目标变化时触发离开和进入。只高亮第二条槽，门把手和其他槽不变化。远处可选择整把锁，近处进入精细模式。可选的放大观察视角只改变表现，不能增加服务端触及距离。
2. **按下**。服务端重新验证眼睛位置、遮挡、距离、权限和部件版本，记录玩家、手、实例、部件、控件、初始位置与按下偏移。按住滑块的边缘时，滑块不应瞬移到鼠标中心。
3. **捕获与拖动**。后续视线与锁的局部工作平面求交，把点投影到轨道。若起止点为 A、B，进度为 clamp(dot(P−A,B−A)/|B−A|²,0,1)，再扣除按下时的偏移。要先排除零长度轨道。视线稍微越过槽边时仍保留原目标，不能跳到第三条槽。几乎平行时保留上次有效值。门或船运动时每次用最新参照系重算。
4. **松开或取消**。松开时由脚本决定卡入哪一档。按键取消、越距、遮挡、换手、部件被拆、玩家离线、切维度或脚本重载时释放捕获。服务端不能因为客户端丢失松开事件而永久占锁。
5. **多人**。默认按控件独占，同一把锁上的不同滑槽可按脚本策略独立操作。客户端只发输入意图，服务端判定最终进度。按变化同步档位、滑块值及锁状态，悬停高亮留在本地。
6. **反馈**。滑动摩擦音、卡位音、阻尼、弹簧回位、开锁条件、舱盖动画和面板内容留给脚本。引擎只承担命中、输入路由、生命周期和必要同步。

## 4　验收顺序

自动测试覆盖同一节点三条窄槽、空隙透过、旋转父节点、前后遮挡、网络还原、按下不跳位、跨槽拖动、双人抢占及取消清理。实机还要核对航行中的平台、镜头移动时的手感与视觉反馈。使用独立临时对象，禁止自动接管已建建筑。
