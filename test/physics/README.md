# 自研求解器离线检查

不用开游戏。源码在 `src/main/java/com/gaodynasty/gdynworld/internal/physics/solver/`，不引用任何 Minecraft 类。

```powershell
./gradlew.bat physicsCheck
```

或者直接用 Git Bash，快得多，还能只跑一项（1 堆叠、2 铰链、3 高速、4 线程和耗时、5 方块船、6 乱来、7 斜滑摩擦和六向连接、绳子、齿轮、8 车、9 改形状和掰掉一块、10 球和凸包、分组、弹簧曲线、11 结构受力、12 软体、`bench` 基准）：

```powershell
sh test/physics/run.sh 2
```

- `SCALAR=1` 关掉 SIMD，结果必须逐位相同。
- `MAIN=HingeProbe` 跑铰链在长力臂、质量悬殊时的探测。
- 第 4、5 项有耗时门槛。笔记本用电池会降到约四分之一速度，这两项可能不过。看开头那行「机器快慢」，约 200 毫秒才是正常速度，也别和别的任务一起跑。
