# 领主纪元（GdynWorld）

Minecraft 1.21.1、NeoForge 21.1，开发环境使用 JDK 21 和仓库自带的 Gradle Wrapper。

[下载最新正式版](https://github.com/gdyn3280301-ship-it/gdynworld/releases/latest) · [历史版本](https://github.com/gdyn3280301-ship-it/gdynworld/releases)

玩家在 Assets 中下载核心 JAR，或选择已包含核心的场景试玩 ZIP。创造附属按需安装。下载后可用 SHA256SUMS.txt 核对文件。

维护者发布时将 gradle.properties 中的 mod_version 与 creation-expansion/build.gradle 中的 version 更新为相同正式版本，提交并推送 main。确认目标提交后创建并推送同名版本标签，例如 `git tag v0.3.6` 和 `git push origin v0.3.6`。支持三段和四段版本号。[自动发布流程](https://github.com/gdyn3280301-ship-it/gdynworld/actions/workflows/release.yml) 通过测试并核对附件后发布。手动选择分支运行只生成测试产物，选择版本标签运行会尝试发布。流程拒绝覆盖已发布的版本。

## 0.3.6 场景试玩

运行 `.\gradlew.bat build` 后执行 `python examples/sable/package_demo.py`，在 `build/libs/` 获取包含核心、三槽锁和装配器的试玩 ZIP。已有开发脚本时请勿重复安装。参见[安装与操作](examples/sable/QUICKSTART.md)、[自定义选区和选中框](examples/sable/README.md)及[角色模型挂件](examples/glb-atlas/README.md)。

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
