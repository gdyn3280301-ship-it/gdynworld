# 给参与开发的 agent

开工前先读 [`COLLABORATION.md`](COLLABORATION.md)，尤其是「核心代码约束」一节。要点：

- 核心代码（`api/script/`、`internal/script/`、`internal/npc/`、`internal/building/`、`internal/economy/`、`internal/faction/`、网络包、控制界面、构建配置）**由 Claude 写**。其他 agent 不直接改，需要时在 `COLLABORATION.md` 的「接口请求」表里写清楚。
- 其他 agent 可以直接写脚本（`run/gdynworld/server_scripts/`、`src/main/resources/gdynworld_scripts/custom/`）、`content/` 下的独立内容、蓝图和素材；语言文件只追加自己的键。
- 加新属性（比如精力）先用脚本 API 做：`NpcData` 存数据、转换 `processes`（需求和供给合在一条里）让调度派人去补、`Bar` 显示。做不到再提接口请求。
- 不做兼容层；先复用原版；所有显示文字进中英语言文件；快捷键避开 E 和 R；不要让时间复杂度爆炸。
- 脚本 API 的完整说明在 `run/gdynworld/server_scripts/README.md`。
