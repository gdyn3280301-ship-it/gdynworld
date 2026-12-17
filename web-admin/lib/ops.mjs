import fs from "node:fs";
import path from "node:path";

const LOCK_ERR_CODES = new Set(["EBUSY", "EPERM", "EACCES"]);

function formatBackupTimestamp(date = new Date()) {
  const pad = (n, len = 2) => String(n).padStart(len, "0");
  return (
    `${date.getFullYear()}${pad(date.getMonth() + 1)}${pad(date.getDate())}` +
    `-${pad(date.getHours())}${pad(date.getMinutes())}${pad(date.getSeconds())}`
  );
}

function moveFileSync(src, dst) {
  try {
    fs.renameSync(src, dst);
  } catch (err) {
    if (err && err.code === "EXDEV") {
      fs.copyFileSync(src, dst);
      try {
        fs.unlinkSync(src);
      } catch {}
    } else {
      throw err;
    }
  }
}

export function readServerProperties(serverDir) {
  const filePath = path.join(serverDir, "server.properties");
  if (!fs.existsSync(filePath)) {
    return { entries: [], map: {} };
  }
  const raw = fs.readFileSync(filePath, "utf8");
  const lines = raw.split(/\r?\n/);
  const entries = [];
  const map = {};

  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith("#") || trimmed.startsWith("!")) continue;
    const eq = trimmed.indexOf("=");
    if (eq <= 0) continue;
    const key = trimmed.slice(0, eq).trim();
    if (!key) continue;
    const value = trimmed.slice(eq + 1);
    entries.push({ key, value });
    map[key] = value;
  }

  return { entries, map };
}

export function writeServerProperties(serverDir, updates) {
  if (!updates || typeof updates !== "object") {
    throw new Error("无效的属性更新对象");
  }

  const normalized = new Map();
  for (const [k, v] of Object.entries(updates)) {
    if (v === undefined) continue;
    const key = String(k).trim();
    if (!key || /[\r\n=]/.test(key)) {
      throw new Error(`非法属性键: ${key}`);
    }
    const val = String(v);
    if (/[\r\n]/.test(val)) {
      throw new Error(`属性值不能包含换行符: ${key}`);
    }
    normalized.set(key, val);
  }

  const filePath = path.join(serverDir, "server.properties");
  fs.mkdirSync(serverDir, { recursive: true });

  let eol = "\n";
  let lines = [];
  if (fs.existsSync(filePath)) {
    const raw = fs.readFileSync(filePath, "utf8");
    if (raw.includes("\r\n")) eol = "\r\n";
    lines = raw.split(/\r?\n/);
    if (lines.length > 0 && lines[lines.length - 1] === "") {
      lines.pop();
    }
  }

  const updatedKeys = new Set();
  const out = lines.map((line) => {
    const trimmed = line.trim();
    if (!trimmed || trimmed.startsWith("#") || trimmed.startsWith("!")) {
      return line;
    }
    const eq = line.indexOf("=");
    if (eq <= 0) return line;
    const key = line.slice(0, eq).trim();
    if (normalized.has(key)) {
      updatedKeys.add(key);
      return `${key}=${normalized.get(key)}`;
    }
    return line;
  });

  for (const [key, val] of normalized.entries()) {
    if (!updatedKeys.has(key)) {
      out.push(`${key}=${val}`);
    }
  }

  fs.writeFileSync(filePath, out.join(eol) + eol, "utf8");
  return readServerProperties(serverDir);
}

export function enableRcon(serverDir, configPath, config, password) {
  const pwd = String(password ?? "");
  if (pwd.length < 6) {
    throw new Error("RCON 密码至少 6 位");
  }
  if (/[\r\n]/.test(pwd)) {
    throw new Error("RCON 密码不能包含换行符");
  }

  const port = 25575;
  writeServerProperties(serverDir, {
    "enable-rcon": "true",
    "rcon.port": String(port),
    "rcon.password": pwd,
  });

  if (!config.rcon || typeof config.rcon !== "object") {
    config.rcon = { host: "127.0.0.1", port, password: pwd };
  } else {
    config.rcon.host = config.rcon.host || "127.0.0.1";
    config.rcon.port = port;
    config.rcon.password = pwd;
  }

  fs.mkdirSync(path.dirname(configPath), { recursive: true });
  fs.writeFileSync(configPath, JSON.stringify(config, null, 2) + "\n", "utf8");

  return { ok: true, port };
}

export function readSyncConfig(serverDir) {
  const filePath = path.join(serverDir, "config", "lordera_creation_sync.json");
  if (!fs.existsSync(filePath)) {
    return {};
  }
  return JSON.parse(fs.readFileSync(filePath, "utf8"));
}

export function writeSyncConfig(serverDir, obj) {
  if (!obj || typeof obj !== "object" || Array.isArray(obj)) {
    throw new Error("同步配置必须为 JSON 对象");
  }
  const filePath = path.join(serverDir, "config", "lordera_creation_sync.json");
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  fs.writeFileSync(filePath, JSON.stringify(obj, null, 2) + "\n", "utf8");
  return obj;
}

export function listMods(serverDir) {
  const modsDir = path.join(serverDir, "mods");
  if (!fs.existsSync(modsDir)) return [];
  const entries = fs.readdirSync(modsDir, { withFileTypes: true });
  const mods = [];
  for (const e of entries) {
    if (!e.isFile() || !e.name.toLowerCase().endsWith(".jar")) continue;
    const full = path.join(modsDir, e.name);
    try {
      const st = fs.statSync(full);
      mods.push({
        name: e.name,
        size: st.size,
        mtimeMs: st.mtimeMs,
      });
    } catch {}
  }
  return mods.sort((a, b) => a.name.localeCompare(b.name));
}

function getModMatchPrefix(filename) {
  const lower = filename.toLowerCase();
  if (lower.startsWith("gdynworld-")) return "gdynworld-";
  if (lower.startsWith("lordera-creation-")) return "lordera-creation-";
  return null;
}

export function stageJarDeploy(serverDir, filename, tempFilePath) {
  const name = String(filename || "").trim();
  if (
    !name ||
    name !== path.basename(name) ||
    /[/\\]/.test(name) ||
    name.includes("..") ||
    name.includes("\0") ||
    !name.toLowerCase().endsWith(".jar")
  ) {
    throw new Error(`非法 Mod 文件名: ${filename}`);
  }
  if (!tempFilePath || !fs.existsSync(tempFilePath)) {
    throw new Error("待部署的临时文件不存在");
  }

  const modsDir = path.join(serverDir, "mods");
  const backupDir = path.join(serverDir, "mods_backup");
  const pendingDir = path.join(serverDir, "mods_pending");
  fs.mkdirSync(modsDir, { recursive: true });

  const lowerName = name.toLowerCase();
  const prefix = getModMatchPrefix(name);
  const matchingExisting = [];

  for (const e of fs.readdirSync(modsDir, { withFileTypes: true })) {
    if (!e.isFile() || !e.name.toLowerCase().endsWith(".jar")) continue;
    const existingLower = e.name.toLowerCase();
    if (existingLower === lowerName || (prefix && existingLower.startsWith(prefix))) {
      matchingExisting.push(e.name);
    }
  }

  const ts = formatBackupTimestamp();
  const backups = [];
  if (matchingExisting.length > 0) {
    fs.mkdirSync(backupDir, { recursive: true });
    for (const existingName of matchingExisting) {
      const src = path.join(modsDir, existingName);
      const dst = path.join(backupDir, `${ts}_${existingName}`);
      fs.copyFileSync(src, dst);
      backups.push(dst);
    }
  }
  const backup = backups.length > 0 ? backups[0] : null;

  const target = path.join(modsDir, name);
  try {
    for (const existingName of matchingExisting) {
      if (existingName.toLowerCase() !== lowerName) {
        fs.unlinkSync(path.join(modsDir, existingName));
      }
    }
    moveFileSync(tempFilePath, target);
    return { status: "deployed", target, backup };
  } catch (err) {
    if (err && LOCK_ERR_CODES.has(err.code)) {
      fs.mkdirSync(pendingDir, { recursive: true });
      const pendingTarget = path.join(pendingDir, name);
      moveFileSync(tempFilePath, pendingTarget);
      return { status: "staged_pending_restart", target: pendingTarget, backup };
    }
    throw err;
  }
}

export function appendAudit(webAdminDir, entry) {
  const filePath = path.join(webAdminDir, "audit.jsonl");
  fs.mkdirSync(webAdminDir, { recursive: true });
  const record = {
    ts: entry?.ts || new Date().toISOString(),
    actor: String(entry?.actor || "system"),
    action: String(entry?.action || ""),
    target: String(entry?.target || ""),
    detail: entry?.detail ?? "",
  };
  fs.appendFileSync(filePath, JSON.stringify(record) + "\n", "utf8");
  return record;
}

export function readAudit(webAdminDir, limit = 100) {
  const filePath = path.join(webAdminDir, "audit.jsonl");
  if (!fs.existsSync(filePath)) return [];
  const max = Math.max(1, Math.min(2000, Number(limit) || 100));
  const raw = fs.readFileSync(filePath, "utf8");
  const lines = raw.split(/\r?\n/);
  const parsed = [];
  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    try {
      parsed.push(JSON.parse(trimmed));
    } catch {}
  }
  return parsed.slice(-max).reverse();
}
