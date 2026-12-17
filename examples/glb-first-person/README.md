# 第一人称机械护臂

需要包含 `RenderHooks.HAND_APPEARANCE` 的开发版。示例仅改变第一人称画面，动作和模型选择由 [Gauntlets.java](client_scripts/Gauntlets.java) 控制。

## 安装与撤销

把本示例的 `assets` 与 `client_scripts` 分别合并到实例的 `gdynworld/packs/local/`，保留子目录。无需复制 test 或生成器。使用其他包时，把模型引用 `local:models/gauntlet` 的前缀替换成实际包 ID。热重载后切到第一人称，空手查看机械护臂，挥击时护臂向前伸，切换物品时跟随装备进度下移。删除对应脚本并重载即可恢复原版。

## 适配模型

- 用 [gauntlet.glb](assets/models/gauntlet.glb) 检查尺寸与朝向。示例共用同一模型，按实际左右手改变偏移和角度。需要非对称手臂时，按 `frame.arm()` 选择各自的模型。
- 返回 `HandAppearance(模型, 姿态, true)` 时保留原版物品及其显示位置，手指与握柄的对齐需要脚本校准。最后一项传 false 会连同原版物品一起隐藏。仅需显隐时可选择 `HIDE_ARM` 或 `HIDE_ALL`。
- 本示例尊重先前脚本的选择。正在使用物品时让原版绘制。地图、望远镜观察和隐身由核心跳过。模型下载中或读取失败时应保留原版手臂和物品。若其他模组先取消整只手的绘制，该次回调也不会执行。
- 用 `python examples/glb-first-person/generate.py` 重新生成示例模型，只依赖 Python 3 标准库。

## 验收

[GauntletsReloadCheck](test/GauntletsReloadCheck.java) 在独立 JVM 里调用工程脚本编译器，检查包路径、重复初始化、新旧脚本替换与关闭。父类路径不能包含预先编译的 Gauntlets。另见 [第一人称渲染检查](../../test/model/FirstPersonCheck.java)。

实机建议依次测试双手空置、右手拿剑左手持盾、左手惯用、吃东西、地图、望远镜、资源缺失和卸载。检查原版手臂没有重影、物品保持可见、视角切换后第三人称不受影响。示例尚未在游戏内校准具体握姿。
