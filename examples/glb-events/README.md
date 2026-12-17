# 跟随 GLB 动画触发粒子与音效

示例为极光羽翼的 Dash 加两个本地节拍，疾跑落地时在左右脚边交替发出微光和紫水晶音效。使用新增的 GlbAnimation.observe，需要含该接口的开发版本。不会改变已有的播放控制器，也不会向服务器发包。

## 体验

1. 从 [极光羽翼](../aurora-wings/) 合并 assets 和 server_scripts 到实例的 gdynworld/packs/local/ 目录。仅测试节拍时不需要 AuroraTrails 和 FxTrail。
2. 把本目录的 client_scripts 合并到同一包，保留 visuals/ClipEvents.java 的路径。不要复制 test 目录。
3. 热重载，用脚本法杖潜行点自己，打开 AuroraWings。F5 切到第三人称，在平地持续疾跑。三档模型都包含 Dash，默认时长 1.2 秒、倍率 1。示例标记在 20% 和 70%，即 0.24 秒和 0.84 秒。这是羽翼节拍，脚边位置使用身体朝向估算，未读取角色足部骨骼。
4. 停下、潜行或起跳后应停止触发。移除 AuroraSteps 并重载，羽翼仍按原配置播放。切换模型时按运动片段实际接触地面的帧重新设置标记。

## 脚本公共库

每个挂载 ID 创建一份 [ClipEvents](client_scripts/visuals/ClipEvents.java)。对不同动作链式调用 track，传入严格递增的归一化标记，范围 (0, 1]。回调收到实体、动作名和从零开始的标记序号。库按弱键隔离实体，重复采样不会重复触发。

见 [AuroraSteps](client_scripts/AuroraSteps.java)。观察器需传入实际的累计 seconds，保留 duration、looping、sequence 和 time。变速使用相位差，暂停不推进。只检查前次相位之后、当前相位以内的标记。首帧、切换片段、重播、时钟回退、时长变化和离屏过久都重新建立起点，不补发之前的事件。单次动作仅在收到末尾采样时触发 100% 标记，中断不保证末尾标记。

示例每个实体每次最多补最近 2 次，间隔超过 0.35 游戏秒直接跳过，全部实体每客户端刻合计最多排队 24 次，32 格外关闭。渲染回调只入队，客户端 tick 再检查实体和挂载并播放。脚本关闭时清理队列和游标，观察器由脚本重载机制撤销。不可用于伤害、库存等权威判定。

## 离线检查

在仓库根目录用 JDK 21 执行纯算法测试。

```powershell
$out = Join-Path $env:TEMP 'gdyn-clip-events'
New-Item -ItemType Directory -Force $out | Out-Null
javac -encoding utf8 -d $out examples/glb-events/client_scripts/visuals/ClipEvents.java examples/glb-events/test/ClipEventsCheck.java
java -cp $out ClipEventsCheck
```

[GlbEventsScriptCheck](test/GlbEventsScriptCheck.java) 使用工程主类和编译依赖，在独立 JVM 调用脚本编译器、登记观察器、撤销后检查残留。不要把已编译示例放进父加载器。以上检查不覆盖游戏内听感与画面。
