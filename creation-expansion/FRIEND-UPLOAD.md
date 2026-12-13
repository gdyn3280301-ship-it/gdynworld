# 朋友和 AI 上传联机资源

> 给好友 AI 的完整流程见[客户端推送与验收手册](FRIEND-AI-GUIDE.md)。日常协作推荐按路径执行 `sync pull` 和 `sync push`。下方的 MCP 直接导入没有 OP 镜像历史、文件基线与 `sync result` 事务保障。

你只需要现有的联机客户端。服务器在线、你的游戏已连到目标服务器、你的账号有二级 OP 时，可以自己上传，服主可以离线。服主需要提前为你开通权限。这个版本的上传权限跟随 OP，无法只授权某个目录。服务端 Java 脚本会在服务器进程里运行，只上传你确认过的源码和素材。

## 直接让 AI 上传

1. 进服后，在领主纪元客户端设置打开「MCP 工具」，点击「复制配置」，把配置填入自己信任的 AI 客户端。MCP 服务运行在你本机，游戏中的连接负责把文件发给服务器。配置中的令牌只留在你自己的 AI 客户端设置里。
2. 把要上传的文件提供给 AI，并告诉它在哪个服务器和哪个路径上传。可以把下面这段连同本指南发给 AI。

   > 我已经用自己的账号连接到目标服务器 `<服务器名或地址>`。请先调用创造附属 MCP 的 `lordera_status`，与我核对当前连接。根据我提供的文件列出将上传的相对路径，文件使用我的专属目录或前缀。收到我的确认后，用 `lordera_import_files` 上传这些文件。普通文本使用文件原文，PNG 和 OGG 使用 `base64:` 加文件字节的 Base64。只提交本次列出的文件。告诉我服务端返回的结果和需要处理的错误。

3. AI 调用 `lordera_import_files` 时传入 `files` 数组。每个文件提供 `root`、`path`、`content`，例如 `root` 为 `server_scripts`、`path` 为 `friends/lin/LinLantern.java`、`content` 为 Java 文件的完整文本。互相引用的脚本、模型和贴图可以在一次调用里一起提交。收到 `ok: true` 后，回到游戏验证效果。

MCP 的 `lordera_list_scripts` 和 `lordera_read_script` 读的是当前玩家的本机文件。更新服务器上已有文件时，先用下面的镜像命令拉取该路径，基于服务器当前版本修改，再用 `sync push` 提交，利用它的冲突检查。

## 用游戏命令上传

AI 没有连接 MCP 时，让它准备好文件，你自己在游戏里执行命令。

1. 输入 `/lordera_creation sync init`，点击聊天里给出的路径，打开该服对应的镜像（可能在 `gdynworld/op_sync/.servers/` 下）。把这个路径告诉 AI。
2. 如果目标已有同名文件，在替换本地副本前，先执行 `/lordera_creation sync pull server_scripts/friends/lin/LinLantern.java`。
3. 让 AI 将文件放进镜像对应位置。然后在聊天栏输入 `/lordera_creation sync push server_scripts/friends/lin/LinLantern.java`，只推送该脚本。上传素材时同样传入路径，例如 `/lordera_creation sync push assets/items/friends/lin/lantern.png`。把 `lin` 和文件名换成自己的。
4. 看到「已推送」和新版本号后，进游戏检查效果。出现冲突时，保留自己的副本，拉取并核对服务器版本后再合并提交。

## 文件放哪里

| 内容 | 镜像相对路径 | MCP `root` |
| --- | --- | --- |
| 服务端 Java 脚本 | `server_scripts/friends/lin/LinLantern.java` | `server_scripts` |
| 客户端 Java 脚本 | `client_scripts/friends/lin/LinLanternClient.java` | `client_scripts` |
| 贴图、模型和声音 | `assets/items/friends/lin/lantern.png` 等，按资源类型放在对应目录 | `assets` |
| 着色器 | `shaders/friends/lin/lantern.fsh` | `shaders` |
| 脚本语言 | `server_scripts/lang/zh_cn.json` 和 `server_scripts/lang/en_us.json` | `server_scripts` |

MCP 的 `path` 从对应 `root` 里开始，例如贴图填 `items/friends/lin/lantern.png`，语言文件填 `lang/zh_cn.json`。中英文语言文件是共用的，先拉取并合并自己的键，再提交。远端 Java 可在本机执行代码。仅在确认服务器和发布者可信后，在「客户端 → 外置脚本」开启「信任当前服务器的客户端脚本」，重新连接后核对回执。

如果工具提示 `permission`，请让服主核对当前游戏账号的 OP 权限。提示 `channel` 时，请核对客户端和服务端的创造附属版本。脚本导入后有编译报错时，用 `/lordera scripts list` 查看状态，把具体错误交给 AI 修正，再重传对应文件。
