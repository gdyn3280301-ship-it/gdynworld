import net from "node:net";

const TYPE_AUTH = 3;
const TYPE_COMMAND = 2;

function encodePacket(id, type, body) {
  const bodyBuf = Buffer.from(body, "utf8");
  const len = 4 + 4 + bodyBuf.length + 2;
  const buf = Buffer.alloc(4 + len);
  buf.writeInt32LE(len, 0);
  buf.writeInt32LE(id, 4);
  buf.writeInt32LE(type, 8);
  bodyBuf.copy(buf, 12);
  buf.writeUInt16LE(0, 12 + bodyBuf.length);
  return buf;
}

/**
 * 轻量零依赖 Minecraft RCON 客户端（单次短连接：认证 → 发命令 → 收回包 → 关闭）。
 */
export function sendRconCommand({ host = "127.0.0.1", port = 25575, password = "" }, command, timeoutMs = 5000) {
  return new Promise((resolve, reject) => {
    if (!password) {
      reject(new Error("未配置 RCON 密码（请在 server.properties 开启 enable-rcon=true 并设置 rcon.password，再填入 web-admin/config.json）"));
      return;
    }
    const socket = net.createConnection({ host, port });
    let buffer = Buffer.alloc(0);
    let authed = false;
    let settled = false;

    const finish = (err, result) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      socket.destroy();
      if (err) reject(err);
      else resolve(result);
    };

    const timer = setTimeout(() => finish(new Error("RCON 连接超时（请确认服务器已启动且 enable-rcon=true）")), timeoutMs);

    socket.on("error", (err) => finish(new Error(`RCON 连接失败: ${err.message}`)));
    socket.on("connect", () => {
      socket.write(encodePacket(1, TYPE_AUTH, password));
    });
    socket.on("data", (chunk) => {
      buffer = Buffer.concat([buffer, chunk]);
      while (buffer.length >= 4) {
        const len = buffer.readInt32LE(0);
        if (len < 10 || len > 1024 * 1024) {
          finish(new Error("无效的 RCON 响应包"));
          return;
        }
        if (buffer.length < 4 + len) return;
        const id = buffer.readInt32LE(4);
        const body = buffer.subarray(12, 4 + len - 2).toString("utf8");
        buffer = buffer.subarray(4 + len);

        if (!authed) {
          if (id === -1) {
            finish(new Error("RCON 密码错误"));
            return;
          }
          if (id === 1) {
            authed = true;
            socket.write(encodePacket(2, TYPE_COMMAND, command));
          }
        } else if (id === 2) {
          finish(null, body);
          return;
        }
      }
    });
  });
}

export async function probeRcon(rconCfg) {
  if (!rconCfg || !rconCfg.password) {
    return { configured: false, online: false, message: "RCON 未配置" };
  }
  try {
    const out = await sendRconCommand(rconCfg, "list", 2500);
    return { configured: true, online: true, message: out.trim() || "在线" };
  } catch (err) {
    return { configured: true, online: false, message: err.message };
  }
}
