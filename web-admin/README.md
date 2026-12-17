# LordEra Web Admin（领主纪元服务器管理面板）

零第三方依赖（基于 Node.js 26 内置模块），直接管理 `build/distributions/LordEra-Server-1.21.1`。

## 快速启动
双击 `start-panel.bat`，或在终端执行：
```powershell
node web-admin/server.mjs
```
浏览器打开：`http://localhost:8088`

## 初始账号（首次启动自动写入 `users.json`，请登录后及时改密）
| 用户名 | 初始密码 | 角色 | 可访问资源包 |
|---|---|---|---|
| `admin` | `lordera123` | 管理员 | 全部（`*`） |
| `myh` | `myh123456` | 创作者 | `friends_myh` |
| `raccoon` | `raccoon123` | 创作者 | `friends_raccoon` |

## 开启一键热重载与远程控制台（RCON）
文件上传、在线编辑、实时日志流无需 RCON 即可直接使用。如需在网页里直接点「热重载脚本」或发命令：
1. 编辑 `build/distributions/LordEra-Server-1.21.1/server.properties`：
   ```properties
   enable-rcon=true
   rcon.port=25575
   rcon.password=你的强密码
   ```
2. 把同一个密码填进 `web-admin/config.json` 的 `rcon.password`。
3. 重启一次 MC 服务器即可（RCON 仅连接 `127.0.0.1`，不对外暴露）。
