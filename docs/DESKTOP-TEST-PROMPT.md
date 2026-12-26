# 台式机 Gemini 专项排查提示词（撞栅栏 / 原木 / 农田发卡）

> 直接让台式机上的 Gemini 读取本文件并按步骤排查即可。当前代码基准：`v0.5.5`（commit `efff8a6`）。

## 问题现象（用户实测反馈）
1. 存档已确认开启 `yieldingTerrain = true`（树叶可穿、悬空玻璃桥可压碎）。
2. **撞木板手感正常**，但**撞原木、栅栏、农田**在实际游玩（台式机高刷屏、正常车速 30~60 km/h）时仍然**一卡一卡的**。
3. 此前在笔记本上用 `SinkVideoTest` 录的 20 FPS 视频（90 km/h / 25 m/s）看起来顺滑，**没有复现出台式机实玩的顿挫感**。

## 已知线索（请优先核实，不要重复踩坑）
1. **原木漏配材质**：`src/main/java/com/gaodynasty/gdynworld/internal/physics/backend/Materials.java` 的 `bearing()` 里有 `BlockTags.PLANKS`（木板），但**漏了 `BlockTags.LOGS`（原木）**，导致撞原木根本没走屈服逻辑，退回了旧的刚性 `Crash.hit()`（每碎一格刹停再反推）。
2. **高速扫掠 CCD 回退（`World.java` `sweep()`）**：
   - `World.java` 末尾 `finish()` 里的 `sweep()` 会对高速刚体做连续碰撞检测；当车在一步内撞进**下一格尚未进入 `narrow()`、尚未被 `Pressure.hide()` 隐藏**的屈服方块（尤其是 `OAK_FENCE` / `FARMLAND` 这类静态子体 `part != 0` 或下一层整格方块）时，`sweep()` 会把 `dlt` 强行乘以 `f < 1` **拉回方块表面**，造成每撞一格位置卡顿 1 步（20 FPS 录屏不易察觉，60~144 FPS 高刷屏非常明显）。
   - 请检查 `World.java` 的 `sweep()` 是否在撞栅栏/农田时频繁触发 `swept++`！
3. **车速档位差异（中低速 8~15 m/s vs 测试用的 25 m/s）**：
   - 此前测试只测了 `25 m/s`（90 km/h）；实际游玩常见车速是 `8~15 m/s`（30~55 km/h）。
   - 请重点测试 **中低速（10 m/s、15 m/s）** 撞单层/多排 `OAK_FENCE`、`FARMLAND`、`OAK_LOG`、`DIRT`，逐刻打印 `z`、`vz`、`swept` 计数、`broken` 计数，看是否每格都在“减速/回退 → 碎一格 → 加速 → 再卡住”。
4. **客户端高刷插值 & 方块破坏视觉延迟（60~144+ FPS）**：
   - 查看 `ClientBodies.java`（插值缓冲、`smoothBodyMotion`、Hermite `endSlope`）和 `VehicleCamera.java`：当车辆撞击导致 `vel` 单刻骤变时，高刷渲染帧之间的位置/视角是否出现过冲、回拉或 20Hz 拍子感。
   - 用 `--view --profile` 检查撞击碎方块时的客户端帧时间毛刺，确认是否客户端方块消失比刚体穿入晚 1~2 刻。

## 请按以下顺序执行并输出结论
1. **先做最小化复现**：在 `SinkVideoTest` 里补一组 **中速（10 m/s 和 15 m/s）撞单排/多排栅栏、农田、原木** 的用例，记录每刻 `z`、`vz`、`swept`、`broken`，并加一个**渲染帧级探针**（记录客户端每渲染帧的 `dt` 和车辆渲染坐标 `Δz`）。
2. **定位真正根因**：明确指出是以下哪几项共同导致：
   - (a) `BlockTags.LOGS` 缺失；
   - (b) `World.sweep()` 对屈服方块/栅栏触发 CCD 拉回；
   - (c) `Materials.java` 阈值在中低速下形成“卡一格碎一格”节奏；
   - (d) 客户端高刷插值（`ClientBodies` / `VehicleCamera`）或方块破坏视觉滞后。
3. **给出明确修复方案并直接修复验证**（验收标准：中速 10~15 m/s 和高速 25 m/s 撞栅栏/农田/原木均无 CCD 拉回顿挫、客户端每渲染帧 `Δz` 单调平滑无倒退跳变、`CrashTest --times 3` 30/30 通过）。
