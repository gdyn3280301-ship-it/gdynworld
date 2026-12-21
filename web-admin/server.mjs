import crypto from "node:crypto";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

import { AuthStore } from "./lib/auth.mjs";
import { ensurePackSkeleton, isTextEditable, listDirectory, listPacks, resolveSafePackPath, validateUploadedAsset } from "./lib/files.mjs";
import { appendAudit, enableRcon, listMods, readAudit, readServerProperties, readSyncConfig, stageJarDeploy, writeServerProperties, writeSyncConfig } from "./lib/ops.mjs";
import { auditPack, createDir, createScriptTemplate, extractZipToPack, renameEntry } from "./lib/pack-tools.mjs";
import { listWorkshopPacks, PortalStore, resolvePublicAssetPath } from "./lib/portal.mjs";
import { probeRcon, sendRconCommand } from "./lib/rcon.mjs";
import { createSnapshot, listSnapshots, rollbackSnapshot } from "./lib/snapshots.mjs";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const configPath = path.join(__dirname, "config.json");
const config = JSON.parse(fs.readFileSync(configPath, "utf8").replace(/^\uFEFF/, ""));

if (!config.sessionSecret) {
  config.sessionSecret = crypto.randomBytes(32).toString("hex");
  fs.writeFileSync(configPath, JSON.stringify(config, null, 2) + "\n", "utf8");
}

const SERVER_DIR = path.resolve(__dirname, config.serverDir || "../build/distributions/LordEra-Server-1.21.1");
const PUBLIC_DIR = path.join(__dirname, "public");
const MAX_UPLOAD_BYTES = Math.max(1, Number(config.maxUploadMb || 256)) * 1024 * 1024;
const auth = new AuthStore(path.join(__dirname, "users.json"), config.sessionSecret);
const portalStore = new PortalStore(path.join(__dirname, "portal.json"), path.join(__dirname, "cdk.json"));

const MIME = {
  ".html": "text/html; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".js": "application/javascript; charset=utf-8",
  ".mjs": "application/javascript; charset=utf-8",
  ".json": "application/json; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".ico": "image/x-icon",
};

function sendJson(res, status, data, extraHeaders = {}) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
    ...extraHeaders,
  });
  res.end(body);
}

function readJsonBody(req, maxBytes = 4 * 1024 * 1024) {
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on("data", (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error("请求体过大"));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on("end", () => {
      try {
        const raw = Buffer.concat(chunks).toString("utf8");
        resolve(raw ? JSON.parse(raw) : {});
      } catch {
        reject(new Error("无效 JSON 请求体"));
      }
    });
    req.on("error", reject);
  });
}

function readLogTail(logFile, maxLines = 200) {
  if (!fs.existsSync(logFile)) return [];
  const stat = fs.statSync(logFile);
  const readBytes = Math.min(stat.size, 256 * 1024);
  const fd = fs.openSync(logFile, "r");
  const buf = Buffer.alloc(readBytes);
  fs.readSync(fd, buf, 0, readBytes, Math.max(0, stat.size - readBytes));
  fs.closeSync(fd);
  const lines = buf.toString("utf8").replace(/\r\n/g, "\n").split("\n");
  return lines.slice(-maxLines).filter((l) => l.length > 0);
}

function filterLogLineForCreator(line) {
  return /\[Sync\]|ScriptRuntime|ClientScriptSync|AssetSync|VfxDefs|ERROR|WARN/i.test(line);
}

function serveStatic(req, res, pathname) {
  const rel = pathname === "/" ? "index.html" : pathname.replace(/^\/+/, "");
  const full = path.resolve(PUBLIC_DIR, rel);
  if (!full.startsWith(PUBLIC_DIR + path.sep) && full !== path.join(PUBLIC_DIR, "index.html")) {
    res.writeHead(403);
    res.end("Forbidden");
    return;
  }
  if (!fs.existsSync(full) || !fs.statSync(full).isFile()) {
    res.writeHead(404);
    res.end("Not Found");
    return;
  }
  const ext = path.extname(full).toLowerCase();
  res.writeHead(200, {
    "Content-Type": MIME[ext] || "application/octet-stream",
    "Cache-Control": "no-cache",
  });
  fs.createReadStream(full).pipe(res);
}

async function handleApi(req, res, url) {
  const pathname = url.pathname;
  const method = req.method || "GET";

  // ---- 公开玩家门户 / 创意工坊 / CDK 兑换接口（无需登录） ----
  if (pathname === "/api/public/portal" && method === "GET") {
    const packs = listWorkshopPacks(SERVER_DIR);
    const rcon = await probeRcon(config.rcon);
    const logFile = path.join(SERVER_DIR, "logs", "latest.log");
    const logStat = fs.existsSync(logFile) ? fs.statSync(logFile) : null;
    const recentlyActive = logStat ? (Date.now() - logStat.mtimeMs < 15 * 60 * 1000) : false;
    return sendJson(res, 200, {
      ok: true,
      portal: portalStore.getPublicPortal(),
      server: {
        online: Boolean(rcon.online || recentlyActive),
        rconOnline: Boolean(rcon.online),
        packCount: packs.length,
        modelCount: packs.reduce((s, p) => s + p.stats.models, 0),
        scriptCount: packs.reduce((s, p) => s + p.stats.scripts, 0),
      },
    });
  }

  if (pathname === "/api/public/workshop" && method === "GET") {
    return sendJson(res, 200, { ok: true, packs: listWorkshopPacks(SERVER_DIR) });
  }

  if (pathname === "/api/public/asset" && method === "GET") {
    const packId = url.searchParams.get("pack") || "";
    const relPath = url.searchParams.get("path") || "";
    const { full, ext } = resolvePublicAssetPath(SERVER_DIR, packId, relPath);
    const mime = MIME[ext] || "application/octet-stream";
    const stat = fs.statSync(full);
    res.writeHead(200, {
      "Content-Type": mime,
      "Content-Length": stat.size,
      "Cache-Control": "public, max-age=120",
    });
    fs.createReadStream(full).pipe(res);
    return;
  }

  if (pathname === "/api/public/redeem" && method === "POST") {
    const body = await readJsonBody(req, 32 * 1024);
    const rconRunner = config.rcon?.password
      ? (cmd) => sendRconCommand(config.rcon, cmd)
      : null;
    const result = await portalStore.redeemCdk({
      code: body.code,
      playerName: body.playerName,
      rconRunner,
    });
    appendAudit(SERVER_DIR, { actor: `player:${result.playerName}`, action: "cdk_redeem", target: result.code, detail: result.rewardName });
    return sendJson(res, 200, { ok: true, result });
  }

  // ---- 公开认证与注册接口 ----
  if (pathname === "/api/auth/login" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const result = auth.authenticate(String(body.username || "").trim().toLowerCase(), body.password);
    if (!result.ok) {
      return sendJson(res, 401, { ok: false, error: result.error });
    }
    const token = auth.signSession(result.user.username);
    return sendJson(res, 200, { ok: true, user: auth.publicUser(result.user) }, { "Set-Cookie": auth.sessionCookieHeader(token) });
  }

  if (pathname === "/api/auth/register" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const { user: created, autoPack } = auth.register(body);
    if (autoPack) {
      try {
        ensurePackSkeleton(SERVER_DIR, autoPack, created.displayName);
      } catch {}
    }
    if (created.status === "active") {
      const token = auth.signSession(created.username);
      return sendJson(
        res,
        200,
        { ok: true, status: "active", autoPack, user: auth.publicUser(created) },
        { "Set-Cookie": auth.sessionCookieHeader(token) }
      );
    }
    return sendJson(res, 200, {
      ok: true,
      status: "pending",
      message: "注册申请已提交，等待管理员审核通过并分配资源包后即可登录。",
    });
  }

  if (pathname === "/api/auth/logout" && method === "POST") {
    return sendJson(res, 200, { ok: true }, { "Set-Cookie": auth.clearCookieHeader() });
  }

  const user = auth.sessionFromRequest(req);
  if (pathname === "/api/auth/me" && method === "GET") {
    if (!user) return sendJson(res, 401, { ok: false, error: "未登录" });
    return sendJson(res, 200, { ok: true, user: auth.publicUser(user) });
  }

  if (!user) {
    return sendJson(res, 401, { ok: false, error: "请先登录" });
  }

  if (pathname === "/api/auth/password" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    auth.changePassword(user.username, body.oldPassword, body.newPassword);
    return sendJson(res, 200, { ok: true });
  }

  // ---- 管理员门户配置 & CDK 管理 ----
  if (pathname === "/api/admin/portal" && method === "PUT") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可修改官网配置" });
    const body = await readJsonBody(req, 256 * 1024);
    const updated = portalStore.updatePortal(body);
    appendAudit(SERVER_DIR, { actor: user.username, action: "portal_update", target: "portal.json" });
    return sendJson(res, 200, { ok: true, portal: updated });
  }

  if (pathname === "/api/admin/cdk" && method === "GET") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可查看兑换码" });
    return sendJson(res, 200, { ok: true, codes: portalStore.listCdks() });
  }

  if (pathname === "/api/admin/cdk" && method === "POST") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可生成兑换码" });
    const body = await readJsonBody(req, 64 * 1024);
    const created = portalStore.createCdks(body);
    appendAudit(SERVER_DIR, { actor: user.username, action: "cdk_create", target: `${created.length} codes`, detail: body.rewardName });
    return sendJson(res, 200, { ok: true, created, codes: portalStore.listCdks() });
  }

  if (pathname === "/api/admin/cdk" && method === "DELETE") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可删除兑换码" });
    const code = url.searchParams.get("code") || "";
    portalStore.deleteCdk(code);
    appendAudit(SERVER_DIR, { actor: user.username, action: "cdk_delete", target: code });
    return sendJson(res, 200, { ok: true, codes: portalStore.listCdks() });
  }

  // ---- 仪表盘状态 ----
  if (pathname === "/api/status" && method === "GET") {
    const logFile = path.join(SERVER_DIR, "logs", "latest.log");
    const logStat = fs.existsSync(logFile) ? fs.statSync(logFile) : null;
    const rcon = await probeRcon(config.rcon);
    const accessiblePacks = listPacks(SERVER_DIR, (id) => auth.canAccessPack(user, id));
    const totalBytes = accessiblePacks.reduce((s, p) => s + p.bytes, 0);
    const totalFiles = accessiblePacks.reduce((s, p) => s + p.files, 0);
    return sendJson(res, 200, {
      ok: true,
      serverDir: SERVER_DIR,
      serverDirExists: fs.existsSync(SERVER_DIR),
      rcon,
      logLastModifiedMs: logStat ? logStat.mtimeMs : null,
      packs: { count: accessiblePacks.length, files: totalFiles, bytes: totalBytes },
      host: {
        hostname: os.hostname(),
        freeMemMb: Math.round(os.freemem() / 1048576),
        totalMemMb: Math.round(os.totalmem() / 1048576),
        uptimeSec: Math.round(process.uptime()),
      },
      limits: { maxUploadMb: config.maxUploadMb || 256 },
    });
  }

  // ---- RCON 命令 & 快捷重载 ----
  if (pathname === "/api/server/command" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const cmd = String(body.command || "").trim().replace(/^\/+/, "");
    if (!cmd) return sendJson(res, 400, { ok: false, error: "命令不能为空" });
    // 创作者只允许触发脚本热重载，其他命令仅管理员可执行
    const isReload = cmd === "lordera scripts reload";
    if (user.role !== "admin" && !isReload) {
      return sendJson(res, 403, { ok: false, error: "创作者账号仅允许执行脚本热重载" });
    }
    const output = await sendRconCommand(config.rcon, cmd);
    return sendJson(res, 200, { ok: true, command: cmd, output });
  }

  // ---- 实时日志（历史尾部 + SSE 推送） ----
  if (pathname === "/api/logs/tail" && method === "GET") {
    const logFile = path.join(SERVER_DIR, "logs", "latest.log");
    let lines = readLogTail(logFile, 250);
    if (user.role !== "admin") lines = lines.filter(filterLogLineForCreator);
    return sendJson(res, 200, { ok: true, lines });
  }

  if (pathname === "/api/logs/stream" && method === "GET") {
    const logFile = path.join(SERVER_DIR, "logs", "latest.log");
    res.writeHead(200, {
      "Content-Type": "text/event-stream; charset=utf-8",
      "Cache-Control": "no-cache",
      Connection: "keep-alive",
    });
    res.write(": connected\n\n");

    let offset = fs.existsSync(logFile) ? fs.statSync(logFile).size : 0;
    const poll = setInterval(() => {
      if (!fs.existsSync(logFile)) return;
      try {
        const st = fs.statSync(logFile);
        if (st.size < offset) offset = 0; // 日志轮转
        if (st.size === offset) return;
        const delta = Math.min(st.size - offset, 256 * 1024);
        const fd = fs.openSync(logFile, "r");
        const buf = Buffer.alloc(delta);
        fs.readSync(fd, buf, 0, delta, offset);
        fs.closeSync(fd);
        offset += delta;
        const lines = buf.toString("utf8").replace(/\r\n/g, "\n").split("\n").filter(Boolean);
        const visible = user.role === "admin" ? lines : lines.filter(filterLogLineForCreator);
        if (visible.length > 0) {
          res.write(`data: ${JSON.stringify({ lines: visible })}\n\n`);
        }
      } catch {}
    }, 800);

    const heartbeat = setInterval(() => res.write(": ping\n\n"), 15000);
    req.on("close", () => {
      clearInterval(poll);
      clearInterval(heartbeat);
    });
    return;
  }

  // ---- 资源包列表 & 目录浏览 ----
  if (pathname === "/api/packs" && method === "GET") {
    const packs = listPacks(SERVER_DIR, (id) => auth.canAccessPack(user, id));
    return sendJson(res, 200, { ok: true, packs });
  }

  if (pathname === "/api/packs/tree" && method === "GET") {
    const packId = url.searchParams.get("pack") || "";
    const rel = url.searchParams.get("path") || "";
    if (!auth.canAccessPack(user, packId)) {
      return sendJson(res, 403, { ok: false, error: `无权访问资源包 ${packId}` });
    }
    const listing = listDirectory(SERVER_DIR, packId, rel);
    return sendJson(res, 200, { ok: true, ...listing });
  }

  // ---- 读取 / 保存文本文件 ----
  if (pathname === "/api/packs/file" && method === "GET") {
    const packId = url.searchParams.get("pack") || "";
    const rel = url.searchParams.get("path") || "";
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权访问该资源包" });
    const { target } = resolveSafePackPath(SERVER_DIR, packId, rel);
    if (!fs.existsSync(target) || !fs.statSync(target).isFile()) {
      return sendJson(res, 404, { ok: false, error: "文件不存在" });
    }
    if (!isTextEditable(target)) {
      return sendJson(res, 400, { ok: false, error: "该文件不是可编辑文本" });
    }
    const content = fs.readFileSync(target, "utf8");
    return sendJson(res, 200, { ok: true, packId, path: rel, content });
  }

  if (pathname === "/api/packs/file" && method === "PUT") {
    const body = await readJsonBody(req, 4 * 1024 * 1024);
    const packId = String(body.pack || "");
    const rel = String(body.path || "");
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权修改该资源包" });
    const { target } = resolveSafePackPath(SERVER_DIR, packId, rel);
    if (!isTextEditable(target)) return sendJson(res, 400, { ok: false, error: "不允许以文本方式保存此扩展名" });
    fs.mkdirSync(path.dirname(target), { recursive: true });
    // 原子替换，避免原地截断修改硬链接快照内容
    const tmp = `${target}.tmp.${Date.now()}`;
    fs.writeFileSync(tmp, String(body.content ?? ""), "utf8");
    fs.renameSync(tmp, target);
    appendAudit(__dirname, { actor: user.username, action: "edit_file", target: `${packId}/${rel}` });
    return sendJson(res, 200, { ok: true, packId, path: rel });
  }

  // ---- 流式 HTTP 大文件上传（直接落盘，不经 MC TCP 通道） ----
  if (pathname === "/api/packs/upload" && method === "POST") {
    const packId = url.searchParams.get("pack") || "";
    const rel = url.searchParams.get("path") || "";
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权上传到该资源包" });
    if (!rel) return sendJson(res, 400, { ok: false, error: "缺少目标路径 path" });
    const { target, relPath } = resolveSafePackPath(SERVER_DIR, packId, rel);
    fs.mkdirSync(path.dirname(target), { recursive: true });
    const tmpFile = `${target}.uploading.${Date.now()}`;
    const out = fs.createWriteStream(tmpFile);
    let received = 0;

    try {
      await new Promise((resolve, reject) => {
        req.on("data", (chunk) => {
          received += chunk.length;
          if (received > MAX_UPLOAD_BYTES) {
            out.destroy();
            reject(new Error(`文件超过单文件上限 ${config.maxUploadMb || 256} MB`));
            req.destroy();
            return;
          }
          if (!out.write(chunk)) {
            req.pause();
            out.once("drain", () => req.resume());
          }
        });
        req.on("end", () => out.end(resolve));
        req.on("error", (err) => {
          out.destroy();
          reject(err);
        });
        out.on("error", reject);
      });
      fs.renameSync(tmpFile, target);
      const warnings = validateUploadedAsset(target, received);
      appendAudit(__dirname, { actor: user.username, action: "upload", target: `${packId}/${relPath}`, detail: `${received}B` });
      return sendJson(res, 200, { ok: true, packId, path: relPath, size: received, warnings });
    } catch (err) {
      try {
        if (fs.existsSync(tmpFile)) fs.unlinkSync(tmpFile);
      } catch {}
      throw err;
    }
  }

  // ---- ZIP 压缩包流式上传并安全解压到资源包 ----
  if (pathname === "/api/packs/upload-zip" && method === "POST") {
    const packId = url.searchParams.get("pack") || "";
    const targetDir = url.searchParams.get("dir") || "";
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权上传到该资源包" });
    const tmpZip = path.join(os.tmpdir(), `lordera-upload-${Date.now()}-${Math.random().toString(36).slice(2)}.zip`);
    const out = fs.createWriteStream(tmpZip);
    let received = 0;
    try {
      await new Promise((resolve, reject) => {
        req.on("data", (chunk) => {
          received += chunk.length;
          if (received > MAX_UPLOAD_BYTES) {
            out.destroy();
            reject(new Error(`ZIP 超过上限 ${config.maxUploadMb || 256} MB`));
            req.destroy();
            return;
          }
          if (!out.write(chunk)) {
            req.pause();
            out.once("drain", () => req.resume());
          }
        });
        req.on("end", () => out.end(resolve));
        req.on("error", (err) => { out.destroy(); reject(err); });
        out.on("error", reject);
      });
      try { createSnapshot(SERVER_DIR, __dirname, packId, user.username, "zip-import-before"); } catch {}
      const result = extractZipToPack(SERVER_DIR, packId, targetDir, tmpZip);
      appendAudit(__dirname, { actor: user.username, action: "upload_zip", target: `${packId}/${targetDir}`, detail: `${result.extractedCount} files` });
      return sendJson(res, 200, { ok: true, ...result });
    } finally {
      try { if (fs.existsSync(tmpZip)) fs.unlinkSync(tmpZip); } catch {}
    }
  }

  // ---- 新建文件夹 / 重命名 / 新建脚本模板 / 体检 / 快照 ----
  if (pathname === "/api/packs/mkdir" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const packId = String(body.pack || "");
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权操作该资源包" });
    const created = createDir(SERVER_DIR, packId, String(body.path || ""));
    appendAudit(__dirname, { actor: user.username, action: "mkdir", target: `${packId}/${created.path || body.path}` });
    return sendJson(res, 200, { ok: true, ...created });
  }

  if (pathname === "/api/packs/rename" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const packId = String(body.pack || "");
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权操作该资源包" });
    const resRen = renameEntry(SERVER_DIR, packId, String(body.from || ""), String(body.to || ""));
    appendAudit(__dirname, { actor: user.username, action: "rename", target: `${packId}/${body.from} -> ${body.to}` });
    return sendJson(res, 200, { ok: true, ...resRen });
  }

  if (pathname === "/api/packs/template" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const packId = String(body.pack || "");
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权操作该资源包" });
    const created = createScriptTemplate(SERVER_DIR, packId, String(body.path || ""), String(body.kind || "item"));
    appendAudit(__dirname, { actor: user.username, action: "new_template", target: `${packId}/${body.path}`, detail: body.kind });
    return sendJson(res, 200, { ok: true, ...created });
  }

  if (pathname === "/api/packs/audit" && method === "GET") {
    const packId = url.searchParams.get("pack") || "";
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权访问该资源包" });
    const audit = auditPack(SERVER_DIR, packId);
    return sendJson(res, 200, { ok: true, audit });
  }

  if (pathname === "/api/packs/snapshots" && method === "GET") {
    const packId = url.searchParams.get("pack") || "";
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权访问该资源包" });
    return sendJson(res, 200, { ok: true, snapshots: listSnapshots(__dirname, packId) });
  }

  if (pathname === "/api/packs/snapshots" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const packId = String(body.pack || "");
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权操作该资源包" });
    const snap = createSnapshot(SERVER_DIR, __dirname, packId, user.username, String(body.reason || "manual"));
    appendAudit(__dirname, { actor: user.username, action: "snapshot", target: packId, detail: snap.id });
    return sendJson(res, 200, { ok: true, snapshot: snap });
  }

  if (pathname === "/api/packs/rollback" && method === "POST") {
    const body = await readJsonBody(req, 64 * 1024);
    const packId = String(body.pack || "");
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权操作该资源包" });
    const rolled = rollbackSnapshot(SERVER_DIR, __dirname, packId, String(body.snapshotId || ""));
    appendAudit(__dirname, { actor: user.username, action: "rollback", target: packId, detail: body.snapshotId });
    return sendJson(res, 200, { ok: true, ...rolled });
  }

  // ---- 删除文件或空目录 ----
  if (pathname === "/api/packs/file" && method === "DELETE") {
    const packId = url.searchParams.get("pack") || "";
    const rel = url.searchParams.get("path") || "";
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权删除该资源包内文件" });
    if (!rel) return sendJson(res, 400, { ok: false, error: "不能删除整个资源包根目录" });
    const { target } = resolveSafePackPath(SERVER_DIR, packId, rel);
    if (!fs.existsSync(target)) return sendJson(res, 404, { ok: false, error: "目标不存在" });
    fs.rmSync(target, { recursive: true, force: true });
    return sendJson(res, 200, { ok: true });
  }

  // ---- 媒体/原始文件预览（PNG / OGG） ----
  if (pathname === "/api/packs/raw" && method === "GET") {
    const packId = url.searchParams.get("pack") || "";
    const rel = url.searchParams.get("path") || "";
    if (!auth.canAccessPack(user, packId)) return sendJson(res, 403, { ok: false, error: "无权访问该资源包" });
    const { target } = resolveSafePackPath(SERVER_DIR, packId, rel);
    if (!fs.existsSync(target) || !fs.statSync(target).isFile()) {
      res.writeHead(404);
      res.end("Not Found");
      return;
    }
    const ext = path.extname(target).toLowerCase();
    const rawMime = {
      ".png": "image/png",
      ".jpg": "image/jpeg",
      ".jpeg": "image/jpeg",
      ".ogg": "audio/ogg",
      ".wav": "audio/wav",
      ".glb": "model/gltf-binary",
    }[ext] || "application/octet-stream";
    res.writeHead(200, { "Content-Type": rawMime, "Cache-Control": "no-cache" });
    fs.createReadStream(target).pipe(res);
    return;
  }

  // ---- 管理员：服务器运维、配置、Jar 部署与审计日志 ----
  if (pathname === "/api/ops/overview" && method === "GET") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可访问运维配置" });
    return sendJson(res, 200, {
      ok: true,
      properties: readServerProperties(SERVER_DIR),
      syncConfig: readSyncConfig(SERVER_DIR),
      mods: listMods(SERVER_DIR),
      rconConfigured: Boolean(config.rcon?.password),
      rconPort: config.rcon?.port || 25575,
      audit: readAudit(__dirname, 60),
    });
  }

  if (pathname === "/api/ops/rcon" && method === "POST") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可配置 RCON" });
    const body = await readJsonBody(req, 16 * 1024);
    const r = enableRcon(SERVER_DIR, configPath, config, String(body.password || ""));
    appendAudit(__dirname, { actor: user.username, action: "enable_rcon", target: `port:${r.port}` });
    return sendJson(res, 200, { ok: true, ...r });
  }

  if (pathname === "/api/ops/properties" && method === "PUT") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可修改 server.properties" });
    const body = await readJsonBody(req, 128 * 1024);
    writeServerProperties(SERVER_DIR, body.updates || {});
    appendAudit(__dirname, { actor: user.username, action: "edit_server_properties", target: "server.properties" });
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === "/api/ops/sync-config" && method === "PUT") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可修改同步配置" });
    const body = await readJsonBody(req, 128 * 1024);
    writeSyncConfig(SERVER_DIR, body.config || {});
    appendAudit(__dirname, { actor: user.username, action: "edit_sync_config", target: "lordera_creation_sync.json" });
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === "/api/ops/deploy-jar" && method === "POST") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可部署 Jar" });
    const filename = url.searchParams.get("filename") || "";
    const tmpJar = path.join(os.tmpdir(), `lordera-jar-${Date.now()}-${Math.random().toString(36).slice(2)}.jar`);
    const out = fs.createWriteStream(tmpJar);
    let received = 0;
    try {
      await new Promise((resolve, reject) => {
        req.on("data", (chunk) => {
          received += chunk.length;
          if (received > MAX_UPLOAD_BYTES) {
            out.destroy();
            reject(new Error(`Jar 超过上限 ${config.maxUploadMb || 256} MB`));
            req.destroy();
            return;
          }
          if (!out.write(chunk)) {
            req.pause();
            out.once("drain", () => req.resume());
          }
        });
        req.on("end", () => out.end(resolve));
        req.on("error", (err) => { out.destroy(); reject(err); });
        out.on("error", reject);
      });
      const deployed = stageJarDeploy(SERVER_DIR, filename, tmpJar);
      appendAudit(__dirname, { actor: user.username, action: "deploy_jar", target: filename, detail: deployed.status });
      return sendJson(res, 200, { ok: true, ...deployed });
    } catch (err) {
      try { if (fs.existsSync(tmpJar)) fs.unlinkSync(tmpJar); } catch {}
      throw err;
    }
  }

  // ---- 管理员：用户、注册审批与邀请码管理 ----
  if (pathname === "/api/users" && method === "GET") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可管理账号" });
    const allPacks = listPacks(SERVER_DIR).map((p) => p.id);
    return sendJson(res, 200, { ok: true, users: auth.listPublic(), invites: auth.listInvites(), allPacks });
  }

  if (pathname === "/api/users" && method === "POST") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可管理账号" });
    const body = await readJsonBody(req, 64 * 1024);
    const saved = auth.upsertUser(body);
    return sendJson(res, 200, { ok: true, user: saved });
  }

  if (pathname === "/api/users/approve" && method === "POST") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可审批账号" });
    const body = await readJsonBody(req, 64 * 1024);
    const targetName = String(body.username || "").trim().toLowerCase();
    const packs = Array.isArray(body.packs) ? [...body.packs] : [];
    if (body.createPersonalPack) {
      const pId = `friends_${targetName}`;
      ensurePackSkeleton(SERVER_DIR, pId, targetName);
      if (!packs.includes(pId)) packs.push(pId);
    }
    const approved = auth.approveUser(targetName, { role: body.role, packs });
    return sendJson(res, 200, { ok: true, user: approved });
  }

  if (pathname === "/api/users" && method === "DELETE") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可管理账号" });
    const targetUser = url.searchParams.get("username") || "";
    auth.deleteUser(targetUser, user.username);
    return sendJson(res, 200, { ok: true });
  }

  if (pathname === "/api/invites" && method === "POST") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可创建邀请码" });
    const body = await readJsonBody(req, 64 * 1024);
    const invite = auth.createInvite({ ...body, createdBy: user.username });
    return sendJson(res, 200, { ok: true, invite });
  }

  if (pathname === "/api/invites" && method === "DELETE") {
    if (user.role !== "admin") return sendJson(res, 403, { ok: false, error: "仅管理员可删除邀请码" });
    const code = url.searchParams.get("code") || "";
    auth.deleteInvite(code);
    return sendJson(res, 200, { ok: true });
  }

  return sendJson(res, 404, { ok: false, error: "接口不存在" });
}

const server = http.createServer(async (req, res) => {
  try {
    const url = new URL(req.url || "/", `http://${req.headers.host || "localhost"}`);
    if (url.pathname.startsWith("/api/")) {
      await handleApi(req, res, url);
    } else {
      serveStatic(req, res, url.pathname);
    }
  } catch (err) {
    if (!res.headersSent) {
      sendJson(res, 400, { ok: false, error: err?.message || "请求处理失败" });
    } else {
      res.end();
    }
  }
});

const host = config.host || "0.0.0.0";
const port = Number(config.port || 8088);
server.listen(port, host, () => {
  console.log(`[LordEra Web Admin] Listening on http://localhost:${port}`);
  console.log(`[LordEra Web Admin] Managing server directory: ${SERVER_DIR}`);
});
