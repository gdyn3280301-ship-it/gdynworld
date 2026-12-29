# 重力、重量与流体挂点

[文档索引](INDEX.md) · 物理、方块与载具 · 历史

排查原版运动分支时参考这份清单。新增力和场先从通用运动接口设计入手。

相关文档　[运动、力与场](PHYSICS-DESIGN.md)

实现顺序、运动所有权和脚本分层见[数学与物理模拟框架](PHYSICS-DESIGN.md)。本清单列出原版接入候选，两份文档共用一套运动调度。

依据本项目 Minecraft 1.21.1、NeoForge 21.1.267 的本地映射源码和当前工作树。供 Claude 接手评估。本文是候选改动清单，未实施。行号按 build/moddev/artifacts/neoforge-21.1.267-sources.jar，版本更新后按方法和调用链重新核对。

## 1　先定语义

- **环境重力**决定自由落体加速度。原版各实体有不同基值。区域或维度优先按倍率修改，保留差异。首版建议只支持沿原版负 Y 的强弱变化和零重力。
- **质量**决定同一外力造成的速度变化。重物在真空中不应仅因质量大而下落更快。若要金属沉、木头浮、羽毛飘，分别定义质量、排水体积、介质密度与阻力。需要玩法化的快慢可另设下坠倍率。
- **介质与主动移动**分开处理。浮力、流体推力、阻力、游泳、飞行和跳跃各有来源。流体方块向哪里扩散属于独立的世界模拟。改变实体重力不要求重写液体扩散。
- 核心提供原值、实体与介质上下文、可撤销修饰和同步。区域、装备、负重、技能、漂浮规则由分层脚本组合。无规则时返回原值。不要全局替换 0.08、0.04 或在 tick 末统一再扣一次 Y 速度。

## 2　P0　通用下坠与生物

| 优先级 | 入口 | 怎么做 |
|---|---|---|
| 先复用 | Attributes.GRAVITY，LivingEntity.getDefaultGravity() 2215 | 生物默认 0.08 格/刻²，属性范围 -1～1，可同步。单个玩家、生物或 NPC 的常驻或限时改动优先用独立 ID 的属性修饰符，退出时只移除自己的修饰。不要覆盖基础值。 |
| 核心候选 1 | Entity.getGravity() 1173 | 原版先检查 isNoGravity()，否则读取虚方法 getDefaultGravity()。需要跨实体或区域场时在最终返回值做一次修饰，保留无重力和原始零值，默认不把无重力对象强行拉下来。属性与环境倍率分开，同一来源只应用一次。方法为 final，普通子类不能覆写，但可做返回值注入。 |
| 只核对 | Entity.applyGravity() 1177、LivingEntity.travel(Vec3) 2219 | 前者向速度加 -g，普通生物则在 travel 中直接读 getGravity()。只改 applyGravity 会漏掉生物，两边一起加力又会重复。要改空气阻力或终端速度时才在相应分支补局部挂点。普通生物竖直阻尼常见为 0.98，并非统一固定终端速度。 |
| 先复用 | GdynNpc.travel、NpcVanillaHooks、MoveMode、FlyMode | 项目已有 getDefaultGravity、applyGravity、isNoGravity、travel 等 NPC 钩子。先写 NPC 脚本验证。检查飞行模式切换、停用、死亡、重载后是否恢复，避免同一规则同时挂 NPC 和全局入口。 |
| 按需 | LivingEntity.getJumpPower / jumpFromGround、Player.travel | 跳跃先用 JUMP_STRENGTH。想保持起跳速度和想保持跳高是两种规则。分别验证疾跑跳、梯子、创造飞行、旁观、鞘翅、缓降和漂浮。缓降下落时会把 g 限制到至多 0.01，漂浮另算目标速度。 |
| 先复用 | Entity.checkFallDamage 1192、Block.fallOn、LivingEntity.causeFallDamage / calculateFallDamage 1647、ServerPlayer.doCheckFallDamage | 原版常规摔伤依据累计距离。先用 SAFE_FALL_DISTANCE、FALL_DAMAGE_MULTIPLIER 和 NeoForge LivingFallEvent。若要按冲击速度或质量结算，需在碰撞消除竖直速度前记录，服务端只结算一次。保留水、干草块、床、史莱姆块和免疫逻辑。 |
| 按需 | Entity.push(Entity)、LivingEntity.knockback、载具碰撞 | 质量影响推挤和惯性时才处理。区分冲量、主动运动和位置校正，不能对 setDeltaMovement 或 Entity.move 的所有调用统一除以质量。 |

## 3　P1　液体与浸没运动

| 对象 | 入口 | 重点 |
|---|---|---|
| 实体与介质接触 | Entity.updateFluidHeightAndDoFluidPushing() 3319、getFluidTypeHeight、getMaxHeightFluidType | 优先用 NeoForge 无参路径的既有采样。读取分介质高度、流向和接触状态。最大浸入高度只能近似浸没比例，精确排水体积应按需计算。区分脚部接触和眼睛浸没。 |
| 水流推力 | IEntityExtension.getFluidMotionScale / isPushedByFluid、FluidType.motionScale / canPushEntity | 水流推力与浮力独立。原版对非玩家会归一化，并有微小流速下限。先走扩展接口，确需改变原版行为时只修饰最终流体推力增量。 |
| 水中生物 | LivingEntity.travel 2228、getFluidFallingAdjustedMovement 2396、getWaterSlowDown、jumpInFluid / sinkInFluid | 水中常见沉降为 g/16，带近零修正，疾游时分支不同。水中速度先用 WATER_MOVEMENT_EFFICIENCY 和 NeoForge SWIM_SPEED。额外浮力按实际浸没量施加，保留上浮、下潜和出水台阶。 |
| 熔岩与其他流体 | LivingEntity.travel 2262、ILivingEntityExtension.moveInFluid、FluidType.move | 浅熔岩会走沉降修正，深熔岩有额外阻尼，两者还会应用 -g/4。不能直接套水的公式。自定义流体可接管移动，尊重返回值，不再叠加第二次通用处理。原版水分支会短路 moveInFluid。 |
| 介质属性 | FluidType.getDensity / getViscosity / getFallDistanceModifier、Entity.updateInWaterStateAndDoFluidPushing | 密度和黏度可作脚本输入，改数值不会让原版自动计算浮沉。水、熔岩、自定义流体对下落距离的重置和衰减分开检查。 |
| 气泡柱与特殊方块 | Entity.onAboveBubbleCol / onInsideBubbleColumn、BubbleColumnBlock、HoneyBlock、PowderSnowBlock、CobwebBlock | 这些会主动设置速度、拖慢移动或清空下落距离。先保留原版，需要质量响应时分别提供局部修饰。 |
| 水生与两栖动物 | AbstractFish、Dolphin、Squid、Turtle、Axolotl、Frog、Drowned、Guardian 的 travel 或 aiStep | 存在自行上浮、下沉、追踪和游动逻辑。仅在实际绕过通用入口时补挂点。另测 Strider 的熔岩站立、Chicken 的缓落、FlyingMob、Allay、蝙蝠和飞行控制器。 |

## 4　P1　非生物、载具与方块

| 对象 | 入口 | 重点 |
|---|---|---|
| 掉落物 | ItemEntity.tick 及 setUnderwaterMovement / setUnderLavaMovement、FluidType.setItemMovement | 空气默认 0.04。水和熔岩用独立浮动分支，可能完全跳过 applyGravity。最适合用木头与金属测试质量、体积和阻力。堆叠数量变化时同步考虑质量和体积。 |
| 经验球 | ExperienceOrb.tick / setUnderwaterMovement | 空气默认 0.03，水中独立上浮。吸附玩家的行为单独保留。 |
| 沙砾与其他下落方块 | FallingBlock.tick 44、FallingBlockEntity.tick 135、causeFallDamage | 区分何时脱离支撑、变成实体后如何下落、落地放置和冲击。实体默认 0.04。零重力若不允许失去支撑后变实体，必须在生成前处理，避免悬空超时掉物。 |
| 船 | Boat.getStatus / floatBoat 630、checkFallDamage | 空气重力读 getGravity()，浮力还有直接读取 getDefaultGravity() 的路径。分别核对吃水、载荷、入水切换和阻尼，仅改公共重力会失衡。 |
| 矿车与骑乘 | AbstractMinecart.getDefaultGravity / applyGravity / moveAlongTrack、骑乘者 travel | 矿车水中 0.005、其他 0.04。区分轨道约束、斜坡、脱轨、乘客挂载和本地操控，不能让载具及乘客重复接受同一外力。 |
| 客户端表现 | Particle.tick、项目 GPU 粒子脚本、下雨雪、模型摆动 | 粒子与天气有各自的视觉算法。按需让脚本读取同一环境场，纯视觉对象不要参加服务端物理或逐粒子联网。 |

## 5　P2　只有改变液体流向或重力方向时再做

1. **世界液体模拟**。FlowingFluid.tick、spread、spreadToSides、getNewLiquid、canSpreadTo、getSlopeDistance、getFlow 分别控制更新、向下优先、横向扩散、液位、流向和推力来源。检查 WaterFluid、LavaFluid 的 getTickDelay、getDropOff、getSlopeFindDistance、源头生成、水岩反应与含水方块。零重力时冻结扩散还是允许横向流动由玩法决定。不要逐刻扫描所有液体。
2. **反重力或横向重力**。负的 GRAVITY 能改变加速度，但不会把天花板变成地面。完整方向切换还涉及 Entity.move / collide、onGround、碰撞箱、支撑方块、台阶、跳跃、梯子、眼高、相机、动画、流体液面、NPC 导航和方块放置。按独立工程评估，不能只改一个 Y 分量。
3. **生物 AI**。重力变化明显影响跳跃或安全落差时，核对 Mob.getMaxFallDistance、WalkNodeEvaluator、JumpControl、MoveControl、FloatGoal、飞行和游泳导航。不要因为一次区域参数变化每刻全量重算路径。

## 6　联机、性能与分批验收

- 服务端决定物理规则，玩家客户端和本地操控载具需要相同的有效值。普通生物属性已有同步路径。脚本区域场若只在服务端存在，需同步紧凑规则或有效参数。核对 LocalPlayer、ServerPlayer.doCheckFallDamage、ServerGamePacketListenerImpl 的移动、载具和悬空判定。当前 getMaximumFlyingTicks 已读取 getGravity()，先验证，保留原版校验。
- getGravity() 也会被非移动逻辑查询。查询必须无副作用，不允许每次读取就扣精力、施力、发包或遍历全部区域。按维度、区段索引候选区域，缓存环境系数，位置跨界、装备、姿态、介质或规则变化时更新。保持原版未命中快路径，拒绝非有限数和非法质量。
- 第一批先做生物属性与 NPC 脚本、跨实体重力倍率及联机验证。第二批做水、熔岩、掉落物和船的浮沉。第三批按需做负重、推挤、AI 和视觉联动。世界流体模拟及任意重力方向单独立项。
- 用 1×、0.25×、0×、2× 对照玩家、NPC、普通动物、鱼、掉落物、沙、船和矿车，记录逐刻 Y 速度、落地时间、落差、伤害与浸没高度。检查进出水、跨区、传送、死亡、上下坐骑、重载、断线重连。无规则与关闭后的行为要与原版一致，专服及双客户端实测无回弹、重复结算或残留修饰。
