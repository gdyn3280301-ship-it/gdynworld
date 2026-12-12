# 领主纪元（GdynWorld）

Minecraft 1.21.1、NeoForge 21.1，开发环境使用 JDK 21 和仓库自带的 Gradle Wrapper。

## 项目目录

- `src/main/` 是领主纪元核心。
- `vanilla-expansion/` 是原版扩展。
- `combat-expansion/` 是战斗附属。
- `run/gdynworld/server_scripts/`、`client_scripts/` 和 `shaders/` 存放根项目开发实例的外置脚本和 Shader。
- [COLLABORATION.md](COLLABORATION.md) 记录分工、接口和各模块的协作约定。

## 启动开发实例

- 在 Windows 双击 `run-combat-dev.bat`，构建核心和战斗附属，然后启动同时加载两者及原版扩展的客户端。
- 在根目录运行 `gradlew.bat runClient`（Windows）或 `./gradlew runClient`（macOS、Linux），启动核心开发实例，读取上述外置脚本。

联调实例使用 `vanilla-expansion/run/combined/`，单独保留它自己的运行配置和存档。Git 同步源码、脚本、蓝图和素材。Minecraft 存档、日志、IDE 配置及构建产物保存在各设备本地。
