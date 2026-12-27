# 给参与开发的 agent

开工前先读 [`COLLABORATION.md`](COLLABORATION.md)，尤其是「核心代码约束」一节。要点：

- 核心代码（`api/script/`、`internal/script/`、`internal/npc/`、`internal/building/`、`internal/economy/`、`internal/faction/`、网络包、控制界面、构建配置）**由 Claude 写**。其他 agent 不直接改，需要时在 `COLLABORATION.md` 的「接口请求」表里写清楚。
- 其他 agent 可以直接写脚本（`run/gdynworld/server_scripts/`、`src/main/resources/gdynworld_scripts/custom/`）、`content/` 下的独立内容、蓝图和素材；语言文件只追加自己的键。
- 加新属性（比如精力）先用脚本 API 做：`NpcData` 存数据、转换 `processes`（需求和供给合在一条里）让调度派人去补、`Bar` 显示。做不到再提接口请求。
- 不做兼容层；先复用原版；所有显示文字进中英语言文件；快捷键避开 E 和 R；不要让时间复杂度爆炸。
- 脚本 API 的完整说明在 `run/gdynworld/server_scripts/README.md`。

- 渲染与特效遵循用户指定的分工。核心提供通用能力（PBR 材质、相机、深度、缓冲和生命周期等），具体外观、触发逻辑、组合与参数优先由外部脚本、模型和可热重载的着色器资源实现。复用现有通道，避免将特定效果写死进 Java。新视觉功能默认保持原版场景外观，地面反射默认关闭。
- 脚本也可以提供公共 API。跨脚本复用的具体效果优先由外部脚本公开类型和方法，写清生命周期、依赖和撤销方式。核心只补缺少的通用能力。
- 将数据来源、作用范围、算法和合成方式分开。方向、颜色、时间、遮罩和目标尽量交给脚本或资源决定，保留反向、局部和非自然效果的可能性。确实依赖引擎的算法也要独立成可替换模块。原版挂点优先复用现有渲染事件和数据，按需启用。

- 外部脚本允许分层并提供自己的抽象和公共 API。同族脚本共用的生命周期和流程可放抽象基类，跨类型复用的能力优先组合为实例字段，具体脚本负责装配。纯算法、接口和数据可直接写成普通 Java 类型。按实际复用需要提取，避免为单个玩法增加核心接口。
- 设计组件时把字段路径和技能 ID 当作存档契约，区分每份实例与共享状态。修改公共层时验证依赖方重载和无关实例保留。参见脚本手册「脚本可以自己提供抽象层」和 demo/parts/。
- **物理载体与零件以方块/方块实体为主**：座位、发动机、方向盘、齿轮、控制器、电路元件等功能件尽量做成方块（可拼装进物理方块空间/船体），螺旋桨由「通用转子方块 + 翼片方块」自然涌现；只有特别需要定制外观或专门演出的少数载具（如展示用的小车 `DemoCar`）才使用特殊非方块模型零件。
- **三层归属规范（详见 `docs/LAYERING-REFACTOR.md`）**：已取消 `vanilla-expansion`。① 核心 Java 只放必须核心做的底座与优化（可单开纯享优化，保留 4 根核心法杖）；② 主模组内置脚本（`src/main/resources/lordera_scripts/`）只放必须的基础机制规则底座（冷热、电、撞击、爆炸、倒树等）；③ 具体呈现、方块/物品、工具与编辑器统一放 `creation-expansion`（战斗玩法放 `combat-expansion`）。
- **打包、推送与发版规范**：统一按 [`docs/RELEASE-AND-BUILD-GUIDE.md`](docs/RELEASE-AND-BUILD-GUIDE.md) 执行（两处版本号同步、干净 `git worktree` 跑完根项目与 `creation-expansion` 全套 `build` 及 `.github/release.py`、本机推送走代理 `http://127.0.0.1:10808`、推送 `v*` Tag 后验收 GitHub Release 两个 JAR 与 `SHA256SUMS.txt`）。
