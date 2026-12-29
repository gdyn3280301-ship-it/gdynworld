# 创造附属的材料、能源与动力标准

[文档索引](INDEX.md) · 创造附属、玩法与界面 · 规划

查基础材料、传动与功能方块的归属。涉及脚本和核心边界时以三层规范为准。

相关文档　[三层架构与代码归属](LAYERING-REFACTOR.md)

> **创建日期**：2026-12-27  
> **定位**：做整个生态的**「通用最小公倍数标准」**——宁少勿多、极其克制，提供最经典、公认的基础矿物/合金/能源/动力标准与精致工业美学示范件（对标 *Create: Aeronautics*），所有静态内容一律用 NeoForge `DeferredRegister` 注册为**正牌真物品/真方块（零动态槽占用）**，交互与物理逻辑通过热重载脚本与标准 `Part` 挂载。

## 1　已记录的基础能力

1. **通用能源与动力规范层（`creation.energy`）**
   - `Energy`（国际单位 `J` / `W` / `dt`、开放 `Energy.Type`、`Source`/`Sink`/`Store` + 可选转轴接口 `Shaft`、`Energy.at(level, pos)` / `Energy.on(body)` 复合式跨脚本发现表）
   - `EnergyBankPart`（通用蓄能：电池/油箱/魔力池）、`FuelEnginePart`（燃料动力+废热）、`PowerDrivePart`（平滑降功率驱动）、`PowerGridBridgePart`（真 MNA 电网桥接）
2. **工程师核心工具（3 件真物品，32×32 工业像素美术）**
   - `lordera_creation:engineering_meter`（万能工程表：5 种实时 3D 视野 + 黄铜标尺 HUD + 潜行单点精密读数）
   - `lordera_creation:brass_wrench`（黄铜工程师扳手：旋转/切档/潜行无损拆收）
   - `lordera_creation:physics_assembler`（物理装配仪：免潜行 + 准星实时 3D 预览框 + 一键物理化/停靠）
3. **时代 IV 航空与载具成品（6 个立体 3D 真方块，独立「领主纪元-航空载具」创造栏）**
   - `aviation_seat`、`rotor_hub`、`aero_blade`、`vector_thruster`、`gyro_stabilizer`、`turbine_core`

## 2　后续材料与动力规划

### Stage 1 · 标准工业金属与矿石基石包（当前优先）
- **7 种经典基础矿石（含原矿、粗矿、金属锭、金属块）**：
  - 浅层：**锌 (`zinc`)**、**锡 (`tin`)**
  - 中深层：**铅 (`lead`)**、**锂 (`lithium`)**、**铝土矿 (`aluminum`)**
  - 深层/特种：**钴 (`cobalt`)**、**钛 (`titanium`)**
- **3 种经典标准合金**：
  - **黄铜 (`brass`)** = 铜 + 锌（精密机械/仪表/齿轮/弹壳）
  - **青铜 (`bronze`)** = 铜 + 锡（早期耐腐锅炉/水车/机械件）
  - **工业钢 (`steel`)** = 铁 + 炭（重工业/装配仪/结构/枪械/装甲）
- **克制半成品（只留 3 类）**：常用金属**板 (`plate`)**、**齿轮 (`gear`)**、**铜/铝线 (`wire`)**。
- **生态互通**：统一挂 NeoForge 标准 Tag（`c:ores/*`、`c:raw_materials/*`、`c:ingots/*`、`c:plates/*`、`c:gears/*`、`c:wires/*`），配世界自然矿物生成数据包与统一精致金属色板贴图。

### Stage 2 · 时代 I～II：真热力冶炼与自然/蒸汽机械能
- **耐火合金炉 (`alloy_kiln`)**：接 `Heat` 真实温度（`≥450°C` 炼黄铜/青铜，`≥800°C` 炼工业钢），暴露热重载脚本表 `AlloyRecipes` 供第三方脚本扩展。
- **一阶自然机械能**：**水车 / 风车转子**（输出 `Energy.Type.MECHANICAL` + `Energy.Shaft`）+ **机械压板机**（锭 → 板/齿轮/线）。
- **二阶蒸汽动力**：**蒸汽锅炉 + 蒸汽机**（烧煤加热水读取真实 `Heat`，输出高扭矩机械轴能）。

### Stage 3 · 时代 III：电气化与真直流电网
- **机电互逆核心**：**直流发电机 (`dynamo`)** ↔ **工业电动机 (`electric_motor`)**（机械转轴 ↔ `core.electric.ElectricGrid` 真实伏特/安培互逆转换）。
- **工业电力 6 件套真方块**（立体模型，替代旧占位方块）：
  - 绝缘铜缆/接线柱、蓄电池箱（铅酸/锂电两档，接 `EnergyBankPart`）、陶瓷刀闸开关、玻璃保险丝盒、绕线升/降压变压器、工业探照灯 & 电磁线圈。
- **电热熔炼炉 (`electric_furnace`)**：用电驱动 `Heat` 达到 `1000°C+`，解锁**铝 / 钴 / 钛**高温冶炼。

### Stage 4 · 全链路生存配方闭环（时代 I → IV）
- 为工程师工具、工业机器、电力方块与 6 个航空真方块补齐完整、合理的生存合成配方树与阶段解锁衔接，跑通“挖矿 → 合金冶炼 → 机械/蒸汽 → 电气化 → 手搓直升机飞天”完整闭环。

### Stage 5 · 其他领域极简标准（稍后开启）
- **战斗附属 (`combat-expansion`)**：6 基础元素 `Element`（火/冰/水/雷/光/暗）+ `MagicPart`（复用 `Energy.Type.MANA`）+ `GunPart`（接 `Shots.fly`）+ `MeleePart` + 黄铜弹药。
- **生活食材标准 (`creation-expansion`)**：玉米 / 水稻 / 盐 / 面粉 + 接 `Heat` 的通用烹饪锅与 `CookingRecipes`。
