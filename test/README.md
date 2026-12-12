# 像素画测试

这个目录专门存放隔离的测试素材。当前测试主题是一枚紫色水晶碎片，作为物品图标样稿。

| 文件 | 用途 |
|---|---|
| `crystal.png` | 16×16 的原尺寸图标，带透明背景。 |
| `crystal-preview.png` | 128×128 的预览，原图每个像素放大为整齐的 8×8 色块。 |
| `draw-crystal.ps1` | 手写的 16×16 字符网格、调色板和 PNG 导出脚本。 |

每个字符对应一个像素。图标使用 6 种不透明颜色和全透明背景。导出过程逐点写入颜色，预览也逐点复制，所以边缘没有抗锯齿或半透明过渡。画面和导出过程均未使用生图模型。

在 Windows PowerShell 中运行 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\test\draw-crystal.ps1` 可以从网格重新导出图片。脚本会逐像素检查 PNG 的调色板、透明度和 8 倍预览是否与源网格一致。

## 在游戏里测试

`crystal-mod/` 是 GdynWorld 主项目的开发测试源码目录。它注册了紫水晶测试方块和紫水晶碎片，方块六面使用手绘 16×16 材质。可以在创造模式的「自然方块」页拿到方块，也能通过 `/give @s gdynworld_crystal_test:crystal_block` 获取。放下方块后，在生存模式下用镐挖掘会掉落一个紫水晶碎片。

从 GdynWorld 根目录运行：

```powershell
.\gradlew.bat runClient
```

主项目的 `runClient` 会同时加载 GdynWorld 和紫水晶测试内容。发布 JAR 只打包主内容。

## 粘液球蛋糕与工坊

- `draw-slime-cake.ps1` 是手写的 16×16 像素网格。`slime-cake-preview.png` 是逐像素放大 8 倍的预览，游戏使用测试模组里的原尺寸图标。
- 食物 ID 是 `gdynworld_crystal_test:slime_cake`，可以在创造模式的「食物与饮品」页找到。吃掉一份恢复 10 点饱食度，并获得 30 秒跳跃提升 I。
- 在带测试模组的临时世界，用建筑菜单建造「粘液球工坊」。蓝图和首次启动的脚本模板都在 `crystal-mod/src/main/resources/data/gdynworld_crystal_test/`。可以直接编辑运行目录的 `gdynworld/server_scripts/custom/SlimeCakeWorkshop.java`。

### 验收路线

1. 选中一名同阵营 NPC，对工坊执行「入住」让他去烘焙工位。单位栏用彩色库存条显示三种材料和蛋糕的数量。
2. 在同阵营的共享仓库存入粘液球、小麦、糖，让另一名空闲且关闭「听令」的 NPC 帮忙搬运。也可以把材料直接放入工坊木桶。配方是 2 个粘液球、1 个小麦、1 个糖，有工人在岗时每 4 秒尝试烘焙一次。
3. 让一个同阵营 NPC 饱食度低于 10、背包无食物且还有空位，保持空闲并关闭「听令」。附近供餐点也可能接单，单独验证工坊时可关掉附近食堂的营业。
4. 观察 NPC 是否走到工坊取走一份真实蛋糕、自动吃掉并出现跳跃提升。可同时查看工坊木桶里的存货和 NPC 背包。
