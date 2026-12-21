# 领主纪元-创造

领主纪元的开发工具附属，技术 ID 为 `lordera_creation`。依赖领主纪元核心 `gdynworld`，客户端使用 LDLib2 2.2.44 和 Photon 2.2.9。工程和依赖版本独立于本体的构建配置。

## MCP 工具

在领主纪元的客户端设置中打开「MCP 工具」。本机服务默认关闭，开启后仅监听本机回环地址。端口填 0 时优先复用上次成功的端口，被占用时自动重选。用「复制配置」获取带鉴权头的 HTTP 配置，粘贴到可信客户端的 MCP 配置中。客户端若使用其他配置格式，沿用其中的 URL 和 Authorization 请求头。更换端口或重置令牌后需要更新客户端配置。

**请保护配置文件和剪贴板中的令牌。** 即使关闭命令工具，持有令牌的客户端仍可浏览整个游戏实例目录、读取其中的文本文件和日志，并在授权的世界中导入能执行的 Java 脚本。只连接可信工具。导入前建议备份世界与外置文件。

- `lordera_list_dir` 默认返回 100 项，最多 500 项。把结果里的 nextOffset 传给下一次的 offset，翻页期间保持目录和筛选条件不变。`lordera_list_packs` 传 counts=true 才统计文件数量。
- `lordera_read_files` 的 paths 接受 1–16 个游戏目录相对路径，合计最多 512 KiB，逐项返回内容或错误。读取范围包含 saves 和 config，脱敏不能保证识别所有敏感数据。
- `lordera_sync_push` 上传指定全局包，`lordera_sync_pull` 下载到同步镜像，`lordera_sync_rollback` 回滚服务端。三者默认等 250 毫秒。若 done=false，请用返回的 job 调用 `lordera_sync_result`，可传 waitMs=1500，最多 5000。只有 done=true 且 ok=true 才表示收到成功回执。previous_pending 表示正在核对上笔交易，本次操作未开始。重启 MCP 会清除查询记录，不会撤销已提交的修改。
- `lordera_list_scripts`、`lordera_read_script` 和 `lordera_recent_logs` 读取本机文件。联机时，这些文件可能与远端服务器不同。
- `lordera_status` 返回本机世界和玩家状态。联机获取服务端诊断、调用 `lordera_list_slots` 和 `lordera_import_files` 需要服务器安装支持该通道的创造附属，并具有二级 OP 权限。单人集成服直接调用核心接口。
- `lordera_run_command` 需要单独开启，仅限单人集成服，使用玩家自身权限。

连接其他 MCP 服务时，编辑 `config/lordera_creation_mcp.json` 的 `clients` 数组，保留其他字段。下例为一个数组元素。服务名须唯一，地址需指向 Streamable HTTP 端点。无鉴权的本机服务可把 `bearerToken` 留空。

```json
{
  "name": "local-tools",
  "url": "http://127.0.0.1:8000/mcp",
  "bearerToken": "${LOCAL_TOOLS_TOKEN}",
  "enabled": true,
  "timeoutSeconds": 30
}
```

保存后点击「刷新工具」，从磁盘重新读取客户端列表。环境变量需在启动游戏前设置。刷新仅发现工具，不会执行工具。后续对话框可通过 `McpClientManager.cachedTools()` 读取列表，再按服务名和工具名调用 `callTool`。

## 游戏内领主助手（客户端开发版）

在设置中心「AI 设置」选择模型，输入 `/lordera_creation ai` 打开 LDLib2 面板。也可从工作台预览页点击「领主助手」。回车发送，Shift + Enter 换行，也可点击输入框右下角的箭头。关闭界面仍可在聊天中看到请求进度、耗时和错误。面板可逐条复制回复、重试未完成的提问、停止等待或清空会话。

命令 `/lordera_creation ai <问题>` 直接在聊天中收发，和面板共用最近十轮成功对话。`status` 查看状态，`stop` 忽略未返回的回复，`clear` 清除历史与草稿。停止等待无法保证服务商停止计费。所有会话均支持自动调用工具，无需 @。已完成的对话按账号、服务器和模型配置隔离保存。保存本地修改、投稿和推送需要玩家确认。

## 创造窥视镜

在创造模式物品栏打开「领主纪元-创造」，取出创造窥视镜。手持或佩戴时瞄准 NPC，右侧显示名字、生命值、最多两项附属注册的数值及背包占用。手持在世界中右键打开创造自己的 LDLib2 开发台，无需选中 NPC。开发台沿用 LDLib2 的编辑器窗口和检查器样式，中央为实时预览，右侧可修改示例面板标题和按钮文字。改动仅作用于本次预览。

## NPC 行为树

手持创造窥视镜对准 NPC 右键，打开开发台的「NPC 行为树」标签。NPC 是根节点，下面是命令区、常驻区和本体快照公开的子节点。右键展开或折叠，左键查看详情。状态有颜色，箭头标出当前的主命令分支。

右侧检查器展示节点路径、ID、状态、当前动作、部位和局部黑板。分支还显示命令来源、优先级和资源申请状态。界面只在行为树标签可见时刷新。单份快照最多传输 192 个子树节点，超限会提示。标准移动和攻击目前会在分组入口停止展开，等本体公开已创建的成员子树后，界面会按相同快照格式显示。

## 构建

在仓库根目录执行

```powershell
.\gradlew.bat jar
.\gradlew.bat -p creation-expansion build stageClientMods
```

产物是 `creation-expansion/build/libs/lordera-creation-0.1.0.jar`。本地开发依赖放在 `creation-expansion/run/client/mods/`。可用 `.\gradlew.bat -p creation-expansion runClient` 启动该独立实例。若核心 JAR 不在默认位置，传入 `-PcoreJar=<JAR 的绝对路径>`。正式安装将创造、领主纪元核心、LDLib2 和 Photon 放入同一个 NeoForge 1.21.1 客户端的 `mods`。使用 Photon 的 `all` JAR，其中包含 KilaGraph。

## OP 文件镜像

**0.2.2 协作约定**。服务器和所有参与开发的客户端请一起更新。每次换服先执行 `sync init` 查看路径。完整命令见下表。

- 即使用 `push force`，服务器也会比较本次获取清单时的哈希。如果上传途中另一位 OP 修改了相同文件，本次整笔拒绝。保留本地修改，拉取后对比 `.remote` 再合入。
- 拉取先准备撤销文件再写工作区和基线。中断后下一次同步命令会尝试回退，保留中断后编辑器另存的内容。请保留 `.sync_state/pull.pending` 和 `pull.undo`。不要让两个游戏进程同时写同一镜像。
- 超过 30 秒无回包会提示。推送或回滚结果不确定时执行 `/lordera_creation sync result`。有未确认事务时，下一次拉取、推送或回滚先查结果，原操作要重新执行。
- OP 用 `/lordera scripts delivery` 查询在线玩家客户端脚本批次和确认数。用 `/lordera scripts resend <玩家>` 定向重发完整源码，仍遵守对方信任设置。此处不含模型、音频和着色器的加载回执。


联机协作请先读[好友客户端推送与验收手册](FRIEND-AI-GUIDE.md)，含普通玩家接收、OP 单文件推送、冲突、断线和验证流程。另有 [MCP 直接导入与上传简表](FRIEND-UPLOAD.md)。

在游戏内运行 `/lordera_creation sync init`，点击聊天栏里的本机路径即可复制。请用编辑器打开 `init` 输出的实际路径。首个服务器沿用 `gdynworld/op_sync/`，其他地址使用其下的 `.servers/<地址摘要>/`。旧目录若含多服记录则全部使用独立子目录，旧目录原样保留，先拉取再手动合入未推送修改。单人存档仍共用 local 工作区。镜像和服务端使用相同的相对路径，分别为 `server_scripts/`、`client_scripts/`、`shaders/`、`assets/`，服务端脚本语言文件位于 `server_scripts/lang/`。每个服务器在 `.sync_state/` 中维护独立的文件基线。服务端同步操作需要二级 OP，`init` 只创建本地目录。

镜像同步和 `ScriptImport` 只处理白名单中的外置文件。核心和各附属 JAR 中的内置脚本由模组随版本发布，清单、拉取、推送、删除与回滚都不会访问这些内置脚本。

| 命令 | 用途 |
| --- | --- |
| `/lordera_creation sync status` | 比较本地、基线和服务器清单，包含仅服务端存在的文件。 |
| `/lordera_creation sync pull [force] [路径]` | 增量拉取，冲突时生成 `.remote`；加 `force` 先备份到 `.backup/` 再覆盖。 |
| `/lordera_creation sync push [force] [delete] [路径]` | 只推本地变更；`force` 覆盖有冲突的文件，`delete` 提交已跟踪文件的本地删除。 |
| `/lordera_creation sync log` | 查看最近十条服务端操作。 |
| `/lordera_creation sync result` | 按当前服务器和角色查询最近一笔推送或回滚，已提交的推送会补记文件基线。 |
| `/lordera_creation sync rollback <rev>` | 恢复指定快照，成功时写成一个新版本。 |

可以只拉 `server_scripts/combat/` 或 `server_scripts/combat/LightGod.java`，推送也接受相同的路径。服务端逐个核对提交文件的基线 SHA-256，其他文件的更新不影响当前提交。每次推送最多 128 项、16 MiB，客户端自动拆成不超过 900 KiB 的网络包。服务端收齐后一次性导入，未完成的上传在 30 秒后清理。清单会复用未改文件的 SHA-256。PNG 导入要求标准文件头且宽高各不超过 1024，OGG 要有标准开头，语言文件名须使用小写。回滚使用一次核心原子导入，差量大于 128 项或 16 MiB 时会拒绝整次回滚。服务端保留最近十份版本快照，手工修改服务端文件会被下一次文件比对识别。

推送和回滚会通知全服。大文件接收期间，快捷栏上方显示已接收分包数和总分包数。聊天栏显示操作人、推送文件数或回滚目标，成功后显示新版本、当前服务端脚本总数、报错文件数和处理耗时。冲突、上传中断或失败时全服只看到摘要，具体诊断仅供有权限的玩家查看。

客户端发包前保存事务编号和摘要。若上一笔仍待确认，再次推送或回滚只会查询旧事务，请根据回执决定是否重新发起。不要使用 force 猜测上次是否成功。服务端恢复和测试说明见 [客户端脚本发布与恢复](../docs/client-script-delivery.md)。

## Photon Shader Graph

在单人创造世界输入 `/photon_editor`，打开 Photon 的项目编辑器。

1. 新建 FX 项目，在 Resources 创建一个 Shader Graph，再创建 Shader Graph Material 并引用这张图。
2. 给粒子发射器的 Renderer 指定该 Material。图负责算颜色和透明度，材质负责为同一张图选择贴图、颜色和其他参数。
3. 先将粒子的 UV 接到贴图采样。采样颜色接 Base Color，采样透明度乘玩家可调的淡入淡出值后接 Alpha。加上 Depth Fade 后，粒子进入地面时可以柔和淡出。保存图后，在场景中查看效果。
4. 常见火焰、传送门、护盾或热浪也可从 Kila Material 的预设开始。需要加自己的计算时，再导出为 Shader Graph 继续编辑。同一张图可以被多个材质复用。

当前可在 Photon 内创建和预览特效。创造开发台与领主纪元技能的 Photon 播放入口尚待接入。已有的 `Shaders`、`ModelFx` 和手写 GLSL 继续走现有入口。

参考 [Photon 入门](https://low-drag-mc.github.io/LowDragMC-Doc/en/photon2/getting-started.html)、[Shader Graph 指南](https://low-drag-mc.github.io/LowDragMC-Doc/en/photon2/shaders-and-gpu/shader-graph-getting-started.html)和 [Kila Material](https://low-drag-mc.github.io/LowDragMC-Doc/en/photon2/shaders-and-gpu/kila-material.html)。

## 开发顺序

| 阶段 | 要交付的能力 | 验收 |
|---|---|---|
| 1 · 脚本工具 | 脚本列表、编辑、保存确认、编译错误定位和一个效果预览。优先复用已有脚本管理与热重载入口。 | 一份错误脚本能定位到源文件与行号。修正后可以重新编译、启用并预览一个效果。 |
| 2 · 调试与效果库 | 查看节点阶段、等待原因、派单来源和供需；提供动画、粒子和着色器预览。内联标记先支持物品图标、阵营旗帜与头像，再扩到字号、多行和渐变。 | 查看单个 NPC 的等待原因，预览一段动画和带图标的本地化文本。 |
| 3 · AI 工具 | 台词与脚本创作分模型路由，例如 DeepSeek。脚本可调用台词接口。游戏内指令生成候选脚本并给出编译诊断，发布复用核心的 OP 权限和热重载流程。 | 死亡事件用说话者快照异步生成台词；一条写码指令生成候选，通过编译且获得授权后可启用。 |
| 4 · 多语言 | 语言适配和编译器依赖放创造，具体语言和接入顺序待定。 | 至少一种新语言的错误定位回作者源文件，产物按核心脚本生命周期加载。 |

核心提供内联富文本 API。创造附属内置物品、PNG 图标和方括号转义脚本。在世界中使用 `/lordera_creation richtext` 预览，详见[脚本扩展、测试和交接](docs/inline-example/README.md)。

## 核心接口请求

| 优先 | 请求 | 当前边界 |
|---|---|---|
| 首个闭环 | 查询脚本、编译候选及读取结构化诊断、OP 审核发布 | 先核对已有 OP 文件管理和热重载，复用服务端权限与失败回滚。诊断至少含源文件、行列、级别和消息。 |
| 首个闭环 | 客户端界面注册与预览 | 创造提供界面实现。核心提供稳定界面 ID、只读数据和操作入口；可先从脚本编辑器接一个界面。 |
| 调试阶段 | NPC、建筑、上层执行树的只读快照 | 只为打开调试视图的客户端提供所需数据，记录节点阶段、等待资源、命令来源和拒绝原因。 |
| AI 阶段 | 通用事件与文本展示 | 先核对核心 AI 台词旧入口清理情况。核心保留通用事件和气泡／消息，创造提供异步模型调用、死亡台词及脚本接口。 |
| 多语言阶段 | 编译器适配注册与产物加载 | 核心保留脚本加载、挂载、诊断展示和重载。创造负责语言适配与定位映射。 |

核心接口由 Claude 负责。创造的实现由 Codex 负责。当前优先级和验收记录见 [协作清单](../COLLABORATION.md#claude-当前执行清单)。

## 游戏内 AI 创作台

本体需含 ScriptValidation。开发时可以先编译本体，再用 `gradlew.bat -p creation-expansion -PcoreJar=../build/classes/java/main compileJava processResources` 检查附属，无须替换运行目录的 jar。

1. 运行 `/lordera_creation sync init` 创建本机镜像。不同服务器有各自的工作区。初始化不会自动下载远端脚本。OP 可以先用 sync pull 同步需要的依赖。
2. 输入 `/lordera_creation ai` 打开创作台。直接描述需求，助手自动查阅手册、搜索镜像和试编。左栏顶部 + 新建，选中对话后右键改名，Delete 或垃圾桶按钮删除，回车确认。
3. 默认使用服务器共享通道，服主须先在服务端 AI 设置开启并配置 OpenAI 兼容模型。玩家可在客户端 AI 设置开启“创作使用自己的 Key”，直连支持工具调用的 OpenAI 兼容端点或 Ollama。所有对话均可自动调用创作工具。
4. 示例 `/lordera_creation ai 做一个跟随玩家的星光效果，先核对脚本手册`。运行中继续发送可补充要求，`/lordera_creation ai stop` 停止，`/lordera_creation ai clear` 清空当前会话。
5. 任务结束后，点 ± 查看文件、差异和工具摘要。勾号保存到本地镜像，回转箭头撤销当前会话最近一次保存。保存与撤销都检查本地冲突。差异预览最多 2 万字符，发布前务必检查完整源文件。未保存草稿和撤销记录不跨重启保留。
6. 预览内的上箭头向服主投稿。OP 本地保存后可对单个文件查看状态、拉取和推送，操作需要点第二次确认。模型没有同步、远端删除或强推权限。多文件有依赖时先检查完整改动，再使用现有同步命令按共同目录一次发布。

### 附件与 F2 截图

- 输入栏的剪贴板按钮读取本次复制的图片或文件。也可直接拖入图片、Java 脚本或 UTF-8 文本。每条最多 4 份，文本合计不超过 48,000 字节。
- 文件夹按钮打开当前游戏实例的 `screenshots/`，不存在时创建。最新 F2 按修改时间选择其中最新的 PNG。图片长边缩至最多 1024 像素，小图不放大。
- 悬停标签查看附件名称、图片尺寸和附件大小。待发送标签可点 × 移除。点图片打开灯箱，Esc 或关闭按钮退出，右下角可用系统应用打开。点脚本或文本直接打开原文件。无源文件的剪贴板图片或截图按需生成临时 PNG。
- 点击发送后才将内容交给模型。共享通道只发送文本附件。图片可在本机预览，发送图片需配置支持视觉的自带 Key 模型。附件只保留在当前会话内存，重新进服后不从历史 JSON 恢复。

### 服主审核

- 投稿队列保存在服务器 gdynworld/agent_submissions，使用独立 JSON 存储。每位玩家最多 5 个待审，队列上限 256 个，每份最多 24 个文件、约 1 MiB。投稿不会执行代码。
- 二级 OP 使用 `/lordera_creation ai queue` 查看编号，`/lordera_creation ai review <UUID>` 打开本地审阅草稿。审阅前先初始化镜像。确认内容、权限和依赖后保存并按正常同步流程发布。处理完用 `/lordera_creation ai archive <UUID>` 归档，归档与发布独立。
- 客户端试编只检查源码类型和语法。服务端不能信任投稿者的客户端校验结果。Java 热脚本拥有运行环境权限，必须人工审查，尤其是文件、网络、反射和静态初始化。

### 费用与隐私

共享创作会把对话、读取的源码或文档片段经服务器发给配置的服务商。现场上下文开关沿用附带 API 上下文设置。默认使用玩家名作为创作目录建议。已完成问答保存在本机 gdynworld/agent_history，按服务器、账号和端点区分，不保存附件及原始工具结果。

默认限制为每人每天 25 次模型请求、10 万 Token，全服每天 100 万 Token。客户端 AI 设置 → 生成参数 → 每次运行的模型调用上限，默认 32 轮，范围 1–128。每次请求模型计一轮，多项并行返回的工具调用合计一轮。到限后点重试箭头可保留草稿继续，采用最新设置。另发新任务、清空会话或离开服务器会丢弃暂停进度。服务端先按请求字节数和最大输出预留预算，收到用量后结算，未收到用量或中断时保留预扣。账本 config/lordera_agent_usage.json 按服务器本地日期更新。这是应用层限制，服主仍应配置供应商侧费用上限。

### 附属扩展

使用创造附属的 com.gaodynasty.lordera.creation.api.agent.AgentRegistry。扩展工具名以 addon_ 开头，双端使用相同定义。文档使用 assets/<modid>/ 下的 Markdown 资源。反射包前缀需以点结尾。现场提供器在客户端主线程采集，工具在后台运行。扩展是受信任的 Java 代码，只注册只读、无副作用的工具。

checks 下的 AgentCheck、StreamCheck、RunnerCheck 为独立 Java 21 测试。运行时加 -ea，类路径包含编译后的本体、附属、ECJ、游戏依赖和本体 src/main/resources。RunnerCheck 只请求临时本机模拟端点。
