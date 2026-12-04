# 领主纪元-原版扩展

这是仓库内的独立 Gradle 工程。当前版本面向 Minecraft 1.21.1、NeoForge 21.1.267、Java 21 和 Curios 9.6.1。主模组与扩展分别拥有源码、运行目录和发布 JAR。

在仓库根目录执行以下命令。

```powershell
.\gradlew.bat -p vanilla-expansion build
.\gradlew.bat -p vanilla-expansion runClient
```

独立客户端使用 `vanilla-expansion/run/standalone`。Gradle 启动前会把 Curios 放到对应开发实例的 `mods` 目录。构建产物位于 `vanilla-expansion/build/libs`，发布时需和匹配的 Curios 一起安装。

联调时用 Claude 构建的主模组 JAR，或从当前主工程打包一份。运行配置只在传入 `coreJar` 时启用，路径相对于扩展工程。联调目录为 `vanilla-expansion/run/combined`。

```powershell
.\gradlew.bat jar
.\gradlew.bat -p vanilla-expansion '-PcoreJar=../build/libs/gdynworld-0.1.0.jar' runCombinedClient
```

主模组 JAR 文件名随版本调整，更新主模组后重新打包即可。联调参数只用于开发客户端的运行时。

现有内容包括粘液球蛋糕和轻羽挂坠。挂坠用线、铜锭和羽毛合成，佩戴在 Curios 项链槽时增加 2 格安全摔落距离。
