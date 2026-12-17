import fs from "node:fs";
import path from "node:path";

const PACK_ID_RE = /^[a-z0-9][a-z0-9_-]{0,63}$/;
const TEXT_EXTS = new Set([".java", ".json", ".fsh", ".vsh", ".glsl", ".txt", ".md", ".mcmeta", ".properties", ".toml", ".mtl"]);

export function packsRoot(serverDir) {
  return path.resolve(serverDir, "gdynworld", "packs");
}

export function resolveSafePackPath(serverDir, packId, relPath = "") {
  if (!PACK_ID_RE.test(packId)) {
    throw new Error(`非法包名: ${packId}`);
  }
  const root = packsRoot(serverDir);
  const packDir = path.resolve(root, packId);
  if (!packDir.startsWith(root + path.sep)) {
    throw new Error("路径越界");
  }
  const normalized = String(relPath || "").replace(/\\/g, "/").replace(/^\/+/, "");
  if (normalized.split("/").some((seg) => seg === ".." || seg === ".")) {
    throw new Error("非法相对路径");
  }
  const target = path.resolve(packDir, normalized);
  if (target !== packDir && !target.startsWith(packDir + path.sep)) {
    throw new Error("路径越界");
  }
  return { root, packDir, target, relPath: normalized };
}

function summarizeDir(dir) {
  let files = 0;
  let bytes = 0;
  const walk = (d) => {
    let entries;
    try {
      entries = fs.readdirSync(d, { withFileTypes: true });
    } catch {
      return;
    }
    for (const e of entries) {
      if (e.name.startsWith(".")) continue;
      const full = path.join(d, e.name);
      if (e.isDirectory()) walk(full);
      else if (e.isFile()) {
        files++;
        try {
          bytes += fs.statSync(full).size;
        } catch {}
      }
    }
  };
  walk(dir);
  return { files, bytes };
}

export function listPacks(serverDir, filterFn = () => true) {
  const root = packsRoot(serverDir);
  if (!fs.existsSync(root)) return [];
  const entries = fs.readdirSync(root, { withFileTypes: true });
  const packs = [];
  for (const e of entries) {
    if (!e.isDirectory() || e.name.startsWith(".")) continue;
    if (!PACK_ID_RE.test(e.name) || !filterFn(e.name)) continue;
    const dir = path.join(root, e.name);
    let meta = {};
    const metaFile = path.join(dir, "pack.json");
    if (fs.existsSync(metaFile)) {
      try {
        meta = JSON.parse(fs.readFileSync(metaFile, "utf8"));
      } catch {}
    }
    const stats = summarizeDir(dir);
    packs.push({
      id: e.name,
      name: meta.name || e.name,
      version: meta.version || "1.0.0",
      description: meta.description || "",
      files: stats.files,
      bytes: stats.bytes,
    });
  }
  return packs.sort((a, b) => a.id.localeCompare(b.id));
}

export function listDirectory(serverDir, packId, relPath = "") {
  const { target, relPath: cleanRel } = resolveSafePackPath(serverDir, packId, relPath);
  if (!fs.existsSync(target) || !fs.statSync(target).isDirectory()) {
    throw new Error("目录不存在");
  }
  const entries = fs.readdirSync(target, { withFileTypes: true })
    .filter((e) => !e.name.startsWith("."))
    .map((e) => {
      const full = path.join(target, e.name);
      const st = fs.statSync(full);
      const childRel = cleanRel ? `${cleanRel}/${e.name}` : e.name;
      const ext = path.extname(e.name).toLowerCase();
      return {
        name: e.name,
        path: childRel,
        isDir: e.isDirectory(),
        size: e.isFile() ? st.size : 0,
        mtimeMs: st.mtimeMs,
        ext,
        editable: e.isFile() && TEXT_EXTS.has(ext) && st.size <= 2 * 1024 * 1024,
      };
    })
    .sort((a, b) => (a.isDir === b.isDir ? a.name.localeCompare(b.name) : a.isDir ? -1 : 1));

  return { packId, path: cleanRel, entries };
}

export function validateUploadedAsset(filePath, sizeBytes) {
  const warnings = [];
  const ext = path.extname(filePath).toLowerCase();
  if (ext === ".glb" && sizeBytes > 16 * 1024 * 1024) {
    warnings.push(`GLB 体积 ${(sizeBytes / 1048576).toFixed(2)} MB 超过核心上限 16 MB，客户端不会加载`);
  }
  if (ext === ".png") {
    if (sizeBytes > 4 * 1024 * 1024) {
      warnings.push(`PNG 体积 ${(sizeBytes / 1048576).toFixed(2)} MB 超过 4 MB 上限`);
    }
    try {
      const fd = fs.openSync(filePath, "r");
      const header = Buffer.alloc(24);
      fs.readSync(fd, header, 0, 24, 0);
      fs.closeSync(fd);
      const isPng = header.subarray(0, 8).equals(Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]));
      if (!isPng) {
        warnings.push("文件头不是合法 PNG");
      } else {
        const w = header.readUInt32BE(16);
        const h = header.readUInt32BE(20);
        if (w > 2048 || h > 2048) {
          warnings.push(`PNG 尺寸 ${w}×${h} 超过核心上限 2048×2048`);
        }
      }
    } catch {}
  }
  return warnings;
}

export function ensurePackSkeleton(serverDir, packId, authorName = "") {
  const { packDir } = resolveSafePackPath(serverDir, packId, "");
  if (fs.existsSync(packDir)) return false;
  for (const sub of ["server_scripts", "client_scripts", "assets/models", "assets/items", "shaders", "lang"]) {
    fs.mkdirSync(path.join(packDir, sub), { recursive: true });
  }
  fs.writeFileSync(
    path.join(packDir, "pack.json"),
    JSON.stringify(
      {
        id: packId,
        name: authorName ? `${authorName} 的资源包` : packId,
        version: "1.0.0",
        description: "通过 LordEra Web Admin 自动创建的创作者资源包",
      },
      null,
      2
    ) + "\n",
    "utf8"
  );
  return true;
}

export function isTextEditable(filePath) {
  return TEXT_EXTS.has(path.extname(filePath).toLowerCase());
}
