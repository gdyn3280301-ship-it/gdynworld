# 服务器自动清理规则

[文档索引](INDEX.md) · 创造附属、玩法与界面 · 需求对照

核对触发条件、清理对象和保护范围。默认值以安装版本的脚本配置为准。

相关文档　[自动化测试与性能采样记录](TEST-RESULTS.md)

> **定位**：专为领主纪元（GdynWorld）设计的智能服务器清理机器人，不仅管原版掉落物与多余实体，更重点处理**物理撞击/爆炸产生的无主残骸与碎块**。
> **实现位置**：纯服务端规则脚本（`RuleScript`，默认可开关），支持所有参数在脚本设置界面实时配置与热重载；全部播报与提示文本写入中英语言文件。

## 1　双触发机制（定时巡检 + `ServerLoad` 负载自适应）

1. **常规巡检**（默认每 `intervalSeconds = 300` 秒）
   - 若服务器空闲（MSPT < `idleSkipMspt` 且待清理对象少于 `minSweepCount`），自动跳过本次清理，不打扰玩家。
2. **高压应急**（接入核心 `ServerLoad`）
   - 当服务器 MSPT 持续超过 `urgentMspt`（默认 `35 ms`），或全服掉落物 > `maxItems` / 无主物理残骸 > `maxDebris` 时，立即触发应急清理（预告缩短为 `urgentWarnSeconds`，默认 15 秒）。

## 2　清理优先级 & 绝对保护白名单

### 优先清理（按垃圾度排序）
1. **无主临时物理残骸**：`tag` 为空、非存档（无 `keep`）、体积小于阈值且静止或漂移超过 `debrisAgeSeconds`（默认 45 秒）的 `RigidBody` 碎块。
2. **堆积掉落物**：
   - 先尝试把同种邻近掉落物**合并成满堆**；
   - 仍超阈值时优先清理廉价方块掉落（圆石、泥土、沙砾、木板等），按落地时间从旧到新清理。
3. **杂项实体**：插地超时的箭矢/投射物、远离所有玩家且超上限的普通刷怪。

### 绝对保护（永不误删）
- **物理载具与建筑**：带 `keep`/`tag` 的存档刚体、有玩家乘坐或在 `vehicleGraceSeconds`（默认 180 秒）内被操作过的载具/船/飞机；
- **玩家心血与死亡掉落**：玩家死亡后 `deathGraceSeconds`（默认 300 秒）内的掉落物；带自定义命名、附魔、或白名单标签（如 `#gdynworld:cleanup_protected`）的贵重物品；
- **近身与领地保护**：在领地/建筑（`BuildingManager`）内，或距离玩家 `playerSafeRadius`（默认 16 格）内且落地不足 `freshItemGraceSeconds`（默认 60 秒）的物品。

## 3　双形态执行：后台静默 + 视野内可见「清洁无人机」彩蛋

1. **远方无人区块（距最近玩家 > `droneViewRange`，默认 48 格）**
   - 直接后台静默清理，零渲染、零额外物理开销。
2. **玩家视野内（距玩家 ≤ `droneViewRange`，且 `enableDrone = true` 且 `ServerLoad` 宽裕）**
   - 清理触发时，在待清理聚集点附近派出一台轻量**清洁无人机 / 拾荒机器人**（上限 `maxActiveDrones`，默认 3 台）：
     - 飞向垃圾聚集点 → 播放轻微吸附粒子/音效（或光束把碎块吸入机身）→ 收完后原路飞高消失；
     - 若无人机耗时超过 `droneTimeoutSeconds`（默认 12 秒）或服务器进入高压，立即切换后台直清，绝不拖慢服务器。

## 4　玩家交互、失物招领与可配置项

### 指令与预告
- 清理前在 `warnSeconds`（默认 `60, 15, 5` 秒）通过聊天/ActionBar 播报预计清理统计（「预计清理掉落物 X 个、无主残骸 Y 块」）。
- 指令：
  - `/cleanup hold`：玩家请求顺延 60 秒（带冷却防刷屏）；
  - `/cleanup reclaim`：取回最近 `reclaimWindowSeconds`（默认 120 秒）内被误扫的非廉价物品（环形缓存，容量 `reclaimCapacity`）；
  - `/cleanup dryrun` / `/cleanup now`：管理员预览待清理清单 / 立即执行。

### 完整可配置参数表（脚本 `Param` + 配置文件）

| 参数名 | 类型 | 默认值 | 说明 |
|---|---|---:|---|
| `enabled` | `boolean` | `true` | 自动清理总开关 |
| `intervalSeconds` | `int` | `300` | 常规巡检间隔（秒） |
| `idleSkipMspt` | `double` | `15.0` | 低于此 MSPT 且垃圾不多时跳过巡检 |
| `urgentMspt` | `double` | `35.0` | 触发高压应急清理的 MSPT 阈值 |
| `maxItems` | `int` | `600` | 触发应急清理的掉落物总数上限 |
| `maxDebris` | `int` | `60` | 触发应急清理的无主残骸上限 |
| `debrisAgeSeconds` | `int` | `45` | 无主残骸允许滞留时长（秒） |
| `freshItemGraceSeconds` | `int` | `60` | 玩家附近新落地物品保护时长（秒） |
| `deathGraceSeconds` | `int` | `300` | 玩家死亡掉落物保护时长（秒） |
| `vehicleGraceSeconds` | `int` | `180` | 近期操作过的载具保护时长（秒） |
| `playerSafeRadius` | `int` | `16` | 玩家近身保护半径（格） |
| `protectNamedAndEnchanted` | `boolean` | `true` | 保护命名与附魔物品 |
| `protectInBuildings` | `boolean` | `true` | 保护领地/建筑内物品 |
| `mergeBeforeDelete` | `boolean` | `true` | 清理前先合并同类掉落物堆叠 |
| `enableDrone` | `boolean` | `true` | 视野内启用可见清洁无人机彩蛋 |
| `droneViewRange` | `int` | `48` | 触发可见无人机的最大玩家距离（格） |
| `maxActiveDrones` | `int` | `3` | 全服同时存在的清洁无人机上限 |
| `enableReclaim` | `boolean` | `true` | 启用失物招领环形缓存 |
| `reclaimWindowSeconds` | `int` | `120` | 失物招领保留时长（秒） |
| `announceMode` | `enum` | `ACTIONBAR` | 播报位置：`CHAT` / `ACTIONBAR` / `SILENT` |
