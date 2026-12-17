# 右手扫描器与独立浮球

将本示例的 assets、server_scripts 和配套 client_scripts 合并到实例的 gdynworld/packs/local/，保留相对目录，不要复制 test。使用其他脚本包时，修改 [SurveyTool.java](server_scripts/SurveyTool.java) 中两处 local: 资源前缀。需要包含 RIGHT_HAND 挂点的开发版。

## 三步检查

1. 热重载后，用脚本法杖潜行右键自己，开启默认关闭的 SurveyTool。切换至第三人称。空手时肩膀旁只有浮球。也可先握住烈焰棒再开启脚本，工具应立即出现。
2. 把烈焰棒放入角色的**右手**。右手为惯用手时用主手，左手为惯用手时用副手。客户端 [ToolPose.java](client_scripts/ToolPose.java) 应让右臂从肩部平滑抬起，枪口由朝下转为朝前。扫描器握把应落在掌心，青色发光环沿枪口方向往复移动。右手松开烈焰棒后手臂回到原姿，扫描器消失，浮球保持悬浮。把 SurveyTool 的 ALWAYS_SHOW 改为 true 并重载，可让扫描器在手臂放下时继续显示，方便对比两种姿态。调整举起角度和缓动时修改客户端 ToolPose。
3. 关闭 SurveyTool。扫描器和浮球都应撤销。多人测试时让另一名玩家观察切换前后，再让其走出追踪范围并返回，核对当前状态。

## 模型约定

- RIGHT_HAND 和 LEFT_HAND 是身体的物理右手和左手。引擎使用原版 translateToHand 取得当前肩部姿势和细手臂修正，沿手臂局部坐标偏移 (右 −1 / 左 +1, 10, −2) 像素，再绕 X 轴转 −90°。之后继续使用模型的 offset（16 像素一格）、rotate（度）与 scale。掌心对应原版握持基准，不要求 GLB 有手指骨骼。
- 客户端 [ToolPose](client_scripts/ToolPose.java) 让肩部在 5 刻内抬起，收起时借助常驻浮球的回调在 7 刻内放下。未启用控制器时保留原版跑步、挥击和使用动作。举械权重到 1 会覆盖右肩摆动，枪口方向平行于常规视线，未计算近距离目标的视差、弹道和碰撞。可用 out.wrist(x,y,z) 在掌心处独立转动工具，参数是角度。
- 原版整条手臂没有肘关节。要独立转肩、肘、腕，参考 [机械臂](../glb-arm-rig/README.md) 的 out.rotateNode。此操作只影响当前挂载本次姿态，模型中需有对应名称的 TRS 节点。没有节点或有重名会跳过。
- 本帧工具绘制成功且物品仍是烈焰棒时才替换原版物品。第一人称使用独立的视图模型偏移，示例会一并隐藏原版手。在其他包中使用时同步替换客户端与服务端资源前缀。

- [扫描器](assets/models/tech_tool.glb) 的挂载 ID 为 demo:tool。Grip 位于握把原点，GLB 局部 +Y 向上，枪口沿 −Z，Muzzle 位置为 (0, 0.11, −0.47) 格。Idle 每两秒让 Scanner 光环往复一次，握把与枪口不动。
- [浮球](assets/models/survey_orb.glb) 的挂载 ID 为 demo:orb，独立绑定 BODY，Idle 每两秒上下浮动 0.055 格。脚本通过 models() 声明常驻浮球，工具只在显示条件切换时调用 Models.attach 或 Models.remove。两个 ID 不共用撤销逻辑。
- 尺寸单位为格。替换工具模型时保留握把原点和枪口朝向，配套客户端脚本控制举手和原版物品显示。服务端脚本只处理挂载，不修改物品或攻击判定。

用 Python 3 执行 `python examples/glb-tool/generate.py` 可重建两个模型。[ToolAssetsCheck](test/ToolAssetsCheck.java) 在 0、1、2 秒核对实际解析后的握把原点、枪口位置、发光环及浮球位移。
