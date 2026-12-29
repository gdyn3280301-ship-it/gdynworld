# 脚本包与开发环境

[文档索引](INDEX.md) · 开始开发 · 设计

梳理包的边界、资源组织、依赖和调试流程。加载器现状另见核心封口记录。

相关文档　[核心封口与验收](CORE-CLOSURE.md)

**本页导航**

- [1　愿景与定位](#sec-1)
- [2　`pack.json` 最小清单规范](#sec-2)
- [3　标准目录结构](#sec-3)
- [4　命名空间隔离与跨包着色器复用](#sec-4)
- [5　公共库包与字节码依赖感知分代热重载](#sec-5)
- [6　微开发环境（Micro-IDE）与 AI / MCP 工具链](#sec-6)
- [7　三阶段推进计划](#sec-7)

状态：第一阶段（加载、依赖、命名空间、世界包）已由 Claude 在第八十四批实现，实际规范以脚本手册「0. 脚本包」为准；下文保留作设计记录。跨包 GLSL `#include`、`exports`、包级权限 / 所有者、微 IDE 未做。

<a id="sec-1"></a>

## 1　愿景与定位

当前外置脚本以平铺文件形式存放在 `gdynworld/server_scripts/` 与 `gdynworld/client_scripts/`，适合单文件原型，但在大型玩法扩展、多人分发和跨脚本复用时面临依赖隐式耦合、资源命名冲突、整包重载粒度粗和外部 IDE 缺依赖补全的问题。

本规范将脚本升级为**模块化、带版本号、可声明依赖的微模组包（Script Pack）**：

- 形态统一为目录 `gdynworld/packs/<packId>/`（开发态，支持即时编辑与热重载）或归档 `gdynworld/packs/<packId>-<version>.zip`（分发态，只读挂载）。
- 兼容定位：与现有单文件脚本目录并存，不破坏已有开发流；发布内容和跨脚本公共库优先以脚本包交付。
- 职责分层：核心负责包发现、依赖拓扑排序、命名空间隔离与分代热重载；「领主纪元-创造」负责工程脚手架、微 IDE 类路径生成、校验打包和 AI/MCP 语义索引。

<a id="sec-2"></a>

## 2　`pack.json` 最小清单规范

每个脚本包根目录必须包含 `pack.json`：

```json
{
  "id": "lordera-gun-core",
  "version": "1.2.0",
  "apiVersion": "0.3",
  "name": "Lord Era Gun Core",
  "side": "both",
  "depends": {
    "lordera-vfx-core": "^1.0.0"
  },
  "optionalDepends": {
    "lordera-shader-core": ">=1.1.0"
  },
  "after": ["lordera-vfx-core"],
  "exports": [
    "packs.gun.api.*"
  ],
  "permissions": [
    "render.post",
    "audio.stream"
  ]
}
```

| 字段 | 必填 | 约束与语义 |
|---|---|---|
| `id` | 是 | 全局唯一包 ID，匹配 `[a-z0-9][a-z0-9_-]{1,47}`；同时作为默认资源命名空间（规范化为小写，`-` 允许于包 ID，作为 `ResourceLocation` 命名空间时映射或限制为 `[a-z0-9_.-]`）。 |
| `version` | 是 | SemVer（`major.minor.patch`），用于依赖范围校验与联机客户端同步哈希版本。 |
| `apiVersion` | 是 | 所需的领主纪元脚本 API 主次版本；不匹配时拒绝加载并输出诊断，不做隐式兼容层。 |
| `name` | 是 | 人类可读名称（可填语言键，用于脚本列表分组与性能面板展示）。 |
| `side` | 是 | `server` \| `client` \| `both`。`server` 包不向客户端分发；`client`/`both` 的客户端部分复用可信服务器清单同步。 |
| `depends` | 否 | 强依赖表（`packId -> semverRange`）。缺失、版本不满足或出现环依赖时整包不加载，并给出清晰依赖链报错。 |
| `optionalDepends` | 否 | 软依赖表。已安装时校验版本并纳入编译类路径；未安装时跳过，对应可选类不阻塞加载。 |
| `after` | 否 | 显式初始化/钩子注册顺序提示（不构成硬依赖），用于确定同优先级 `@Before/@After` 或内容注册的稳定顺序。 |
| `exports` | 否 | 对下游包公开的 Java 包前缀或类名白名单；省略时默认全部 `public` 类可见，声明后未导出包仅限本包内部访问，降低跨包隐式耦合。 |
| `permissions` | 否 | 声明包使用的高权限/高开销能力标签（如 `render.post`、`audio.stream`、`world.chunk`、`net.custom`），供服主审计与安全策略按包开关。 |

<a id="sec-3"></a>

## 3　标准目录结构

```text
gdynworld/packs/<packId>/
├── pack.json              # 清单（必填）
├── API.md                 # 面向开发者与 AI/MCP 的公共契约文档（可选，库包强烈建议）
├── server_scripts/        # 服务端脚本与纯 Java 公共库源码
├── client_scripts/        # 客户端脚本、HUD、相机与渲染管线编排源码
├── shaders/               # GLSL 着色器源码（.vsh / .fsh / .glsl 公共头文件）
├── assets/                # 贴图、模型、音效等（textures/、models/、sounds/）
├── lang/                  # 语言文件（zh_cn.json、en_us.json），仅归属本包命名空间
└── blueprints/            # 建筑/结构蓝图（.nbt）与关联配置
```

约束：
- `server_scripts/` 与 `client_scripts/` 严格按端编译与隔离，沿用现有双端分离规则。
- `.zip` 包解压/内存挂载后呈现相同虚拟目录结构，只读且按内容哈希缓存。
- 包内语言文件独立加载和独立热同步，变更语言文件不触发 Java 重编译。

<a id="sec-4"></a>

## 4　命名空间隔离与跨包着色器复用

### 4.1 资产与键隔离
- 包内所有资源自动归属 `<packId>:` 命名空间：
  - 着色器：`<packId>:shaders/<relpath>`
  - 贴图与模型：`<packId>:textures/...`、`<packId>:models/...`
  - 语言键：推荐 `<category>.<packId>.<key>`（校验器对越界覆写核心键或他包键发出警告）。
  - 蓝图与空位注册 ID（物品、效果、属性、流体等）：默认强制或推荐以 `<packId>:` 为前缀，避免多包碰撞。
- 内存资源包按包注册并追踪归属，包卸载或禁用时同步释放其虚拟资源句柄与 GPU 纹理/缓冲。

### 4.2 跨包 GLSL `#include`
- 着色器预处理器支持标准化的跨包引入指令：
  - 包内相对引入：`#include "common/noise.glsl"`
  - 跨包命名空间引入：`#include <packId>:common/pbr_brdf.glsl`
- 约束：
  - 仅允许引入 `depends` 或 `optionalDepends` 中已声明且已加载包的 `shaders/` 文件（防止隐式依赖导致分发缺失）。
  - 预处理器维护展开栈与 `#pragma once` 去重，检测循环 `#include`，并通过 `#line` 映射保留原始 `<packId>:<file>:<line>` 的编译错误定位。
  - 当被引入的库包着色器热重载时，依赖图自动标记下游包的受影响着色器程序重编，不波及无关包。

<a id="sec-5"></a>

## 5　公共库包与字节码依赖感知分代热重载

### 5.1 典型公共库包分层
遵循「核心给通用能力，具体效果与抽象由脚本包提供」的分工，公共能力拆分为可独立版本演进的库包：

| 库包 ID | 定位与职责 |
|---|---|
| `lordera-gun-core` | 弹道解算、后坐力曲线、换弹状态机、命中反馈与枪械通用基类/组件（`exports` 供具体武器包复用）。 |
| `lordera-shader-core` | 通用 GLSL 头文件（噪声、色调映射、大气/水体辅助、G-Buffer 解包）与后处理通道模板。 |
| `lordera-vfx-core` | 粒子发射器封装、拖尾/光束几何体、受击闪白、镜头震动与时间线演出组件。 |

### 5.2 字节码依赖感知分代热重载
沿用并扩展现有的分代类加载器（Generational ClassLoader）与依赖组替换机制：

1. **拓扑加载与共享代次**：按 `depends` + `optionalDepends` + `after` 生成 DAG，每个包拥有独立的 `PackClassLoader`，其父/委托链指向核心 API 与已声明依赖包的当前代 `PackClassLoader`（受 `exports` 过滤）。
2. **字节码级反查（常量池 + 注解引用）**：构建每个包的符号引用图（区分真实类/方法常量池引用与钩子目标字符串，避免仅改注释触发误重编）。
3. **最小影响集替换**：
   - 修改叶包（无下游依赖）：仅重编并替换该包的一代 `PackClassLoader`，其挂载与监听重建，其他包零感知。
   - 修改库包（如 `lordera-vfx-core`）：若导出 ABI（公有类/方法/字段签名）变化或实现替换，计算传递下游依赖集合，按拓扑顺序整组试编、构建新一代加载器、原子切换；任一包编译失败则**整组回滚**至上一代，不出现跨代 `ClassCastException`。
   - 着色器/资源/语言变更走各自增量热通道，不触发 Java 代次切换。

<a id="sec-6"></a>

## 6　微开发环境（Micro-IDE）与 AI / MCP 工具链

主要由「领主纪元-创造」附属提供，核心暴露只读元信息与校验/重载钩子：

1. **自动生成外部 IDE 工程与类路径**：
   - 一键生成或同步轻量 Gradle/IDEA 工程配置，自动将领主纪元 `api` 源码/JAR 及当前已安装依赖包（`depends` / `optionalDepends` 的已编译类或源码）加入 classpath，开箱获得完整补全、跳转与静态检查。
2. **按包归因的性能分析与显存统计**：
   - 服务端 tick 耗时（`@Update`、钩子、协程调度）与客户端帧耗、DrawCall、FBO/纹理显存（VRAM）均打上 `packId` 归属标签，在性能面板按包排行，快速定位劣化来源。
3. **命令行与编辑器工作流（`pack validate` / `pack export`）**：
   - `pack validate <packId>`：校验 `pack.json` schema、SemVer 依赖闭合、命名空间越界、语言键完整性、着色器 `#include` 可达性与离线编译检查。
   - `pack export <packId>`：执行 `validate` 后打成干净的 `<packId>-<version>.zip`（排除临时文件与编辑器缓存），附带内容摘要供联机分发。
4. **AI Agent 与 MCP 语义供给**：
   - 自动索引各包的 `pack.json`、`API.md`、`exports` 签名，以及包内注册的物品/方块/技能/属性/蓝图语义表，通过本地 MCP 工具暴露给外部编码 Agent 与游戏内 AI 助手，减少幻觉并支持基于真实库包 API 生成新玩法包。

<a id="sec-7"></a>

## 7　三阶段推进计划

| 阶段 | 负责方 | 核心交付 | 验收标准 |
|---|---|---|---|
| **阶段 1：包加载器与命名空间闭环** | Claude 核心 | `pack.json` 解析与 DAG 依赖校验；`gdynworld/packs/<packId>/` 目录与 `.zip` 挂载；`server_scripts`/`client_scripts`/`lang`/`assets` 命名空间隔离；与现有单文件目录并存。 | 两个示例包（1 个库包 + 1 个依赖它的玩法包）可成功加载；缺依赖/环依赖报明确诊断；改叶包不重载库包，改库包按依赖组原子替换且失败回滚。 |
| **阶段 2：跨包着色器、库包与归因监控** | Claude 核心 + Codex 内容 | 跨包 GLSL `#include <packId>:<file>` 与 `#line` 报错映射；着色器按依赖增量热重载；落地首批公共库包原型（`lordera-shader-core`、`lordera-vfx-core`、`lordera-gun-core`）；性能/VRAM 按 `packId` 归因统计。 | 玩法包通过 `#include <lordera-shader-core>:...` 正常渲染，热改头文件自动重编下游着色器；性能面板可独立查看单包 CPU/GPU/VRAM 开销；卸载包无显存与监听残留。 |
| **阶段 3：微 IDE、校验打包与 MCP 集成** | Codex 创造附属 | 自动生成带依赖包类路径的 IDE 工程；`pack validate` / `pack export` 工具链；`API.md` 与物品/技能/导出符号索引接入 MCP 与游戏内 AI 助手。 | 新建脚本包在外部 IDE 零手工配置即可补全依赖库 API；`pack export` 产物复制到另一客户端/服务端可直接加载；MCP 可查询已安装库包的 `API.md` 与注册语义。 |
