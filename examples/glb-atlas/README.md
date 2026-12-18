# Atlas 第三人称手部绑定

按本地 friends_myh 的 AtlasBody、AtlasBodyClient、AtlasStaffLook 和 AtlasStaffClient 编写。使用包含新版 GlbEquipment 的客户端，在 friends_myh 包中追加 `client_scripts/myh/AtlasGrips.java`，保留原来的四个脚本。旧客户端没有 bindModel 和 actorRoot。无需修改 GLB 或重新注册动画控制器。

* 整身仍由服务器挂在 BODY 上。actorRoot 跳过原版躯干的额外位移和旋转，保留角色整体变换和 AtlasBody 的 24 像素偏移。不要对胸甲分件开启。
* bindModel 的参数依次是子挂件 ID、父挂件 ID、区分大小写的唯一节点名、局部偏移（格）、旋转角（度）。同一角色内先画父模型，再画子模型。当前只允许一层，缺父模型或节点时用子挂件自己的原版挂点。unbindModel 只解除绑定，不卸下挂件。脚本重载会回收旧登记。
* 手腕原点未必在掌心。先以 Idle 调整 bindModel 的 x/y/z，再调整角度。法杖自身有 X +90° 和缩放 0.55，示例抵消这 90°。左右手原版物品分别调 bind。第一人称仍由 AtlasStaffClient 决定。AtlasStaffLook 目前只检查主手，固定挂右侧，左撇子需同步修改服务端挂点和客户端隐藏规则。
* 四件套下依次测试空手、原版剑与副手、法杖，走跑、潜行、切换 LOD，再脱掉一件检查原版挂点回退。绑定只跟随现有动画。当前模型没有 Hold、Aim、Attack 或潜行行走片段。要抬臂瞄准，在已有 AtlasBodyClient.Controller.sample 中对 upperarm_r、forearm_r、hand_r 添加姿势，避免给同一模型注册第二个控制器。
