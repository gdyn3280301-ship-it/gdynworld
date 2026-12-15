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
