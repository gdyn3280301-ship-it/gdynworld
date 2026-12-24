# Blender 导出插件

Blender 4.2 以上。把 `lordera_export` 文件夹打成 zip，Blender 里 Edit → Preferences → Add-ons → 右上角 Install from Disk 选它。面板在 3D 视图侧栏（N）的「领主纪元」。

**现状：检查和写标记这部分离线测过（见下面的命令），插件界面和导出还没在 Blender 里跑过，本机没装 Blender。**

## 面板

- **导出并检查**：导出 GLB，写进动作标记，按游戏的限制查一遍，问题列在面板里。勾着「顺便导出远处两档」会多出 `_lod1.glb`、`_lod2.glb`，离得远自动换。
- **烘顶点动画**：选中的网格在场景帧范围内怎么变形，烘成一张 PNG，给 `MeshFx.vat` 用。旁边的 txt 是静止时的三角形，脚本照着加进 `Mesh`；`extent` 照面板上写的填。最多 2048 个点、2048 帧，每帧点数要一样。

不用 Blender 也能查一个文件：

```powershell
python tools/blender/lordera_export/lordera_glb.py 模型.glb
```

## 名字约定

| 名字 | 是什么 |
|---|---|
| `COL_BOX_x` | 碰撞用的方盒子，可以旋转，不能斜切 |
| `COL_CONVEX_x` | 碰撞用的凸包，刚体最多 64 个角 |
| `COL_MESH_x` | 碰撞用的三角网格，只给不动的东西 |
| `BUILD_x` | 能放方块的长方形平面，四个角，法线朝外 |
| `TRG_x` | 感应区。`Colliders.triggers("包:models/文件").get("x")` 拿到形状，交给 `Bodies.sensor` |
| 其他空物体 | 挂点，脚本按名字取：`ClientBones.socket(...)`、`GlbEquipment.bind(...)`。别重名 |

上面这几种前缀的物体不会画出来，要用网格物体，不能用空物体。

## 动作标记

在动作编辑器里选中动作，打开 Marker → Show Pose Markers，在落脚、开火那一帧加标记并起名。导出后脚本这样听：

```java
GlbAnimation.events("mypack:robot", (entity, clip, event) -> { if (event.equals("step")) 放脚步声; });
```

标记存在 GLB 的 `animations[].extras.lorderaEvents`，每条 `{"name": "step", "time": 0.24}`，单位是秒，自己写工具生成也行。
