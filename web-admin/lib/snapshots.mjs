import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { resolveSafePackPath } from "./files.mjs";

const PACK_ID_RE = /^[a-z0-9][a-z0-9_-]{0,63}$/;
const SNAPSHOT_ID_RE = /^[a-zA-Z0-9_-]+$/;
const MAX_SNAPSHOTS_PER_PACK = 12;

function generateSnapshotId(now = new Date()) {
  const pad = (n, len = 2) => String(n).padStart(len, "0");
  const stamp =
    `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}` +
    `-${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}` +
    `-${pad(now.getMilliseconds(), 3)}`;
  const rand = crypto.randomBytes(2).toString("hex");
  return `${stamp}_${rand}`;
}

function linkOrCopyFile(src, dst) {
  try {
    fs.linkSync(src, dst);
  } catch {
    fs.copyFileSync(src, dst);
  }
}

function copyTreeHardlink(srcDir, dstDir) {
  let fileCount = 0;
  let totalBytes = 0;

  const walk = (src, dst) => {
    fs.mkdirSync(dst, { recursive: true });
    const entries = fs.readdirSync(src, { withFileTypes: true });
    for (const e of entries) {
      const srcPath = path.join(src, e.name);
      const dstPath = path.join(dst, e.name);
      if (e.isDirectory()) {
        walk(srcPath, dstPath);
      } else if (e.isFile()) {
        linkOrCopyFile(srcPath, dstPath);
        fileCount++;
        try {
          totalBytes += fs.statSync(srcPath).size;
        } catch {}
      }
    }
  };

  walk(srcDir, dstDir);
  return { fileCount, totalBytes };
}

function snapshotsRoot(webAdminDir, packId) {
  if (!PACK_ID_RE.test(String(packId || ""))) {
    throw new Error(`非法包名: ${packId}`);
  }
  const base = path.resolve(webAdminDir, "snapshots");
  const packSnapDir = path.resolve(base, packId);
  if (!packSnapDir.startsWith(base + path.sep)) {
    throw new Error("路径越界");
  }
  return packSnapDir;
}

function pruneSnapshots(webAdminDir, packId, keepCount = MAX_SNAPSHOTS_PER_PACK, protectId = null) {
  const packSnapDir = snapshotsRoot(webAdminDir, packId);
  const all = listSnapshots(webAdminDir, packId);
  const toDelete = all.slice(keepCount).filter((item) => item.id !== protectId);
  for (const item of toDelete) {
    const dir = path.join(packSnapDir, item.id);
    try {
      fs.rmSync(dir, { recursive: true, force: true });
    } catch {}
  }
}

function createSnapshotInternal(serverDir, webAdminDir, packId, actor, reason = "", protectId = null) {
  const { packDir } = resolveSafePackPath(serverDir, packId, "");
  if (!fs.existsSync(packDir) || !fs.statSync(packDir).isDirectory()) {
    throw new Error(`资源包目录不存在: ${packId}`);
  }

  const now = new Date();
  const id = generateSnapshotId(now);
  const packSnapDir = snapshotsRoot(webAdminDir, packId);
  const snapDir = path.join(packSnapDir, id);
  const filesDir = path.join(snapDir, "files");

  fs.mkdirSync(filesDir, { recursive: true });
  const { fileCount, totalBytes } = copyTreeHardlink(packDir, filesDir);

  const meta = {
    id,
    packId,
    actor: String(actor || "system"),
    reason: String(reason || ""),
    createdAt: now.toISOString(),
    fileCount,
    totalBytes,
  };

  fs.writeFileSync(path.join(snapDir, "meta.json"), JSON.stringify(meta, null, 2) + "\n", "utf8");
  pruneSnapshots(webAdminDir, packId, MAX_SNAPSHOTS_PER_PACK, protectId);
  return meta;
}

export function createSnapshot(serverDir, webAdminDir, packId, actor, reason = "") {
  return createSnapshotInternal(serverDir, webAdminDir, packId, actor, reason, null);
}

export function listSnapshots(webAdminDir, packId) {
  const packSnapDir = snapshotsRoot(webAdminDir, packId);
  if (!fs.existsSync(packSnapDir)) return [];

  const entries = fs.readdirSync(packSnapDir, { withFileTypes: true });
  const list = [];
  for (const e of entries) {
    if (!e.isDirectory() || !SNAPSHOT_ID_RE.test(e.name)) continue;
    const metaPath = path.join(packSnapDir, e.name, "meta.json");
    if (!fs.existsSync(metaPath)) continue;
    try {
      const meta = JSON.parse(fs.readFileSync(metaPath, "utf8"));
      if (meta && typeof meta === "object") {
        list.push({ id: e.name, ...meta });
      }
    } catch {}
  }

  return list.sort((a, b) => {
    const cmp = String(b.createdAt || "").localeCompare(String(a.createdAt || ""));
    return cmp !== 0 ? cmp : String(b.id || "").localeCompare(String(a.id || ""));
  });
}

export function rollbackSnapshot(serverDir, webAdminDir, packId, snapshotId) {
  if (!SNAPSHOT_ID_RE.test(String(snapshotId || ""))) {
    throw new Error(`非法快照 ID: ${snapshotId}`);
  }

  const { packDir } = resolveSafePackPath(serverDir, packId, "");
  const packSnapDir = snapshotsRoot(webAdminDir, packId);
  const snapDir = path.resolve(packSnapDir, snapshotId);
  if (!snapDir.startsWith(packSnapDir + path.sep)) {
    throw new Error("路径越界");
  }
  const snapFilesDir = path.join(snapDir, "files");
  if (!fs.existsSync(snapFilesDir) || !fs.statSync(snapFilesDir).isDirectory()) {
    throw new Error(`快照不存在: ${snapshotId}`);
  }

  let safetySnapshotId = null;
  if (fs.existsSync(packDir) && fs.statSync(packDir).isDirectory()) {
    const safety = createSnapshotInternal(
      serverDir,
      webAdminDir,
      packId,
      "system",
      `pre-rollback:${snapshotId}`,
      snapshotId
    );
    safetySnapshotId = safety.id;
  }

  fs.mkdirSync(packDir, { recursive: true });
  for (const e of fs.readdirSync(packDir)) {
    fs.rmSync(path.join(packDir, e), { recursive: true, force: true });
  }

  const { fileCount: restoredFiles } = copyTreeHardlink(snapFilesDir, packDir);
  return { restoredFiles, safetySnapshotId };
}
