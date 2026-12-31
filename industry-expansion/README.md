# 领主纪元：工业

独立 NeoForge 1.21.1 低代码附属，模组 ID 为 `lordera_industry`。客户端和服务端都要安装核心、创造和工业。版本随根项目 gradle.properties。

从仓库根目录运行 `.\gradlew.bat -p industry-expansion build`，产物在 `industry-expansion/build/libs/`。任务 `stageCombinedMod` 可手动部署到创造开发客户端。

内置脚本放在 `src/main/resources/lordera_scripts/industry/`，使用独立 Java 包名。资源和数据使用 `lordera_industry` 命名空间。创造现有机器、注册 ID 与配方保留原归属，工业不重复注册。
