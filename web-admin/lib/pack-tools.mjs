import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { execFileSync } from "node:child_process";
import { resolveSafePackPath, packsRoot, validateUploadedAsset } from "./files.mjs";

const MAX_GLB_BYTES = 16 * 1024 * 1024;
const STALE_LOD_THRESHOLD_MS = 60_000;
const LOD_STEM_RE = /^(.+)_lod([12])$/i;
const TEXT_REF_EXTS = new Set([".java", ".json"]);

function ensurePackExists(serverDir, packId) {
  const root = packsRoot(serverDir);
  const { packDir } = resolveSafePackPath(serverDir, packId, "");
  if (!packDir.startsWith(root + path.sep) || !fs.existsSync(packDir) || !fs.statSync(packDir).isDirectory()) {
    throw new Error(`资源包不存在: ${packId}`);
  }
  return packDir;
}

function normalizeRelInput(relPath) {
  return String(relPath || "")
    .trim()
    .replace(/\\/g, "/")
    .replace(/^\/+/, "")
    .replace(/\/+$/, "");
}

function toPosixRel(baseDir, fullPath) {
  return path.relative(baseDir, fullPath).replace(/\\/g, "/");
}

function psSingleQuote(value) {
  return `'${String(value).replace(/'/g, "''")}'`;
}

function toValidJavaIdent(raw, fallback) {
  let cleaned = String(raw || "").replace(/[^A-Za-z0-9_$]/g, "_");
  if (!cleaned) return fallback;
  if (/^[0-9]/.test(cleaned)) cleaned = `_${cleaned}`;
  return cleaned;
}

function toSnakeCase(name) {
  return String(name || "custom_item")
    .replace(/([a-z0-9])([A-Z])/g, "$1_$2")
    .replace(/[^a-zA-Z0-9]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .toLowerCase() || "custom_item";
}

function inferJavaPackage(cleanRel) {
  const match = cleanRel.match(/^(?:server_scripts|client_scripts)\/(.+)$/);
  if (!match) return "";
  const subDir = path.posix.dirname(match[1]);
  if (!subDir || subDir === ".") return "";
  const segments = subDir
    .split("/")
    .filter(Boolean)
    .map((seg) => toValidJavaIdent(seg.toLowerCase(), "pkg"));
  return segments.join(".");
}

function buildTemplateContent({ kind, packId, className, pkgName }) {
  const pkgHeader = pkgName ? `package ${pkgName};\n\n` : "";

  if (kind === "item") {
    const itemId = `${packId}:${toSnakeCase(className)}`;
    return `${pkgHeader}import com.gaodynasty.gdynworld.api.script.ItemScript;
import com.gaodynasty.gdynworld.api.script.ScriptItem;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.List;

public class ${className} extends ItemScript {
    @Override
    public String id() {
        return "${itemId}";
    }

    @Override
    public void configure(ScriptItem def) {
        def.maxStackSize(1);
    }

    @Override
    public InteractionResult onUse(Level level, LivingEntity user, InteractionHand hand, ItemStack stack) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void tooltip(ItemStack stack, List<Component> lines) {
        lines.add(Component.literal("${className}"));
    }
}
`;
  }

  if (kind === "client") {
    return `${pkgHeader}import com.gaodynasty.gdynworld.api.script.client.ClientScript;

public class ${className} extends ClientScript {
    @Override
    public void init() {
        // 注册客户端快捷键、界面或渲染钩子
    }
}
`;
  }

  if (kind === "rule") {
    return `${pkgHeader}import com.gaodynasty.gdynworld.api.script.RuleScript;
import net.minecraft.server.MinecraftServer;

public class ${className} extends RuleScript {
    @Override
    public void onAttach(MinecraftServer server) {
        // 规则脚本启用或重载时调用
    }

    @Override
    public void onDetach(MinecraftServer server) {
        // 规则脚本停用或服务器关闭时调用
    }
}
`;
  }

  if (kind === "shader") {
    return `#version 150

in vec2 uv;
in vec4 vertexColor;
uniform float Time;
uniform float Progress;
out vec4 fragColor;

void main() {
    vec2 p = uv * 2.0 - 1.0;
    float r = length(p);
    float ring = exp(-pow((r - mix(0.2, 0.8, Progress)) * 16.0, 2.0));
    float pulse = 0.5 + 0.5 * sin(Time * 4.0 - r * 8.0);
    vec3 color = mix(vec3(0.15, 0.45, 0.95), vec3(0.85, 0.95, 1.0), pulse * ring);
    float alpha = ring * (1.0 - smoothstep(0.75, 1.0, Progress));
    if (alpha < 0.01) discard;
    fragColor = vec4(color, alpha) * vertexColor;
}
`;
  }

  throw new Error(`不支持的模板类型: ${kind}（仅支持 item / client / rule / shader）`);
}

export function createDir(serverDir, packId, relPath) {
  ensurePackExists(serverDir, packId);
  const cleaned = normalizeRelInput(relPath);
  if (!cleaned) {
    throw new Error("目录路径不能为空");
  }
  const { target, relPath: safeRel } = resolveSafePackPath(serverDir, packId, cleaned);
  if (fs.existsSync(target) && !fs.statSync(target).isDirectory()) {
    throw new Error(`同名文件已存在: ${safeRel}`);
  }
  fs.mkdirSync(target, { recursive: true });
  return { ok: true, packId, path: safeRel };
}

export function renameEntry(serverDir, packId, fromPath, toPath) {
  const packDir = ensurePackExists(serverDir, packId);
  const fromClean = normalizeRelInput(fromPath);
  const toClean = normalizeRelInput(toPath);
  if (!fromClean || !toClean) {
    throw new Error("源路径和目标路径均不能为空");
  }

  const fromResolved = resolveSafePackPath(serverDir, packId, fromClean);
  const toResolved = resolveSafePackPath(serverDir, packId, toClean);

  if (fromResolved.target === packDir || toResolved.target === packDir) {
    throw new Error("不允许重命名资源包根目录");
  }
  if (!fs.existsSync(fromResolved.target)) {
    throw new Error(`源路径不存在: ${fromResolved.relPath}`);
  }
  if (fromResolved.target === toResolved.target) {
    return { ok: true, packId, from: fromResolved.relPath, to: toResolved.relPath };
  }

  const isSameCaseInsensitive =
    process.platform === "win32" &&
    fromResolved.target.toLowerCase() === toResolved.target.toLowerCase();

  if (fs.statSync(fromResolved.target).isDirectory()) {
    const normalizedFrom = fromResolved.target.toLowerCase() + path.sep;
    const normalizedTo = toResolved.target.toLowerCase();
    if (normalizedTo.startsWith(normalizedFrom)) {
      throw new Error("不能将目录移动到自身内部");
    }
  }

  if (!isSameCaseInsensitive && fs.existsSync(toResolved.target)) {
    throw new Error(`目标路径已存在: ${toResolved.relPath}`);
  }

  fs.mkdirSync(path.dirname(toResolved.target), { recursive: true });
  fs.renameSync(fromResolved.target, toResolved.target);
  return { ok: true, packId, from: fromResolved.relPath, to: toResolved.relPath };
}

export function createScriptTemplate(serverDir, packId, relPath, kind) {
  ensurePackExists(serverDir, packId);
  const validKinds = new Set(["item", "client", "rule", "shader"]);
  if (!validKinds.has(kind)) {
    throw new Error(`不支持的模板类型: ${kind}（仅支持 item / client / rule / shader）`);
  }

  let cleaned = normalizeRelInput(relPath);
  if (!cleaned) {
    throw new Error("文件路径不能为空");
  }

  const expectedExt = kind === "shader" ? ".fsh" : ".java";
  if (!path.posix.extname(cleaned)) {
    cleaned += expectedExt;
  }

  const { target, relPath: safeRel } = resolveSafePackPath(serverDir, packId, cleaned);
  if (fs.existsSync(target)) {
    throw new Error(`目标文件已存在: ${safeRel}`);
  }

  const baseName = path.posix.basename(safeRel, path.posix.extname(safeRel));
  const fallbackName =
    kind === "item" ? "NewItem" : kind === "client" ? "NewClientScript" : "NewRuleScript";
  const className = toValidJavaIdent(baseName, fallbackName);
  const pkgName = kind === "shader" ? "" : inferJavaPackage(safeRel);
  const content = buildTemplateContent({ kind, packId, className, pkgName });

  fs.mkdirSync(path.dirname(target), { recursive: true });
  fs.writeFileSync(target, content, "utf8");
  return { ok: true, packId, path: safeRel, kind, content };
}

function shouldSkipArchiveSegment(name) {
  return !name || name.startsWith(".") || name === "__MACOSX";
}

export function extractZipToPack(serverDir, packId, targetRelDir, zipFilePath) {
  ensurePackExists(serverDir, packId);
  const cleanTargetRel = normalizeRelInput(targetRelDir);
  resolveSafePackPath(serverDir, packId, cleanTargetRel);

  const absZip = path.resolve(String(zipFilePath || ""));
  if (!absZip || !fs.existsSync(absZip) || !fs.statSync(absZip).isFile()) {
    throw new Error("待解压的 ZIP 文件不存在");
  }

  const tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), "gdyn-zip-"));
  const extractDir = path.join(tmpRoot, "extracted");
  fs.mkdirSync(extractDir, { recursive: true });

  try {
    let archivePath = absZip;
    if (path.extname(absZip).toLowerCase() !== ".zip") {
      archivePath = path.join(tmpRoot, "upload.zip");
      fs.copyFileSync(absZip, archivePath);
    }

    const psCmd = `Expand-Archive -LiteralPath ${psSingleQuote(archivePath)} -DestinationPath ${psSingleQuote(extractDir)} -Force`;
    execFileSync("powershell", ["-NoProfile", "-Command", psCmd], {
      stdio: ["ignore", "pipe", "pipe"],
      windowsHide: true,
    });

    let extractedCount = 0;
    const warnings = [];

    const walk = (dir) => {
      const entries = fs.readdirSync(dir, { withFileTypes: true });
      for (const entry of entries) {
        if (shouldSkipArchiveSegment(entry.name)) continue;
        if (entry.isSymbolicLink()) {
          warnings.push(`跳过符号链接: ${entry.name}`);
          continue;
        }
        const srcFull = path.join(dir, entry.name);
        const relFromExtract = toPosixRel(extractDir, srcFull);
        if (relFromExtract.split("/").some(shouldSkipArchiveSegment)) continue;

        const destRel = cleanTargetRel ? `${cleanTargetRel}/${relFromExtract}` : relFromExtract;
        const { target: destFull, relPath: safeDestRel } = resolveSafePackPath(serverDir, packId, destRel);

        if (entry.isDirectory()) {
          walk(srcFull);
        } else if (entry.isFile()) {
          fs.mkdirSync(path.dirname(destFull), { recursive: true });
          fs.copyFileSync(srcFull, destFull);
          const stat = fs.statSync(destFull);
          extractedCount++;
          const assetWarnings = validateUploadedAsset(destFull, stat.size);
          for (const w of assetWarnings) {
            warnings.push(`${safeDestRel}: ${w}`);
          }
        }
      }
    };

    walk(extractDir);
    return { extractedCount, warnings };
  } finally {
    fs.rmSync(tmpRoot, { recursive: true, force: true });
  }
}

export function auditPack(serverDir, packId) {
  const packDir = ensurePackExists(serverDir, packId);

  let totalFiles = 0;
  let totalBytes = 0;
  const oversizedGlb = [];
  const invalidPng = [];
  const glbByRel = new Map();
  const textContents = [];

  const walk = (dir) => {
    let entries;
    try {
      entries = fs.readdirSync(dir, { withFileTypes: true });
    } catch {
      return;
    }
    for (const entry of entries) {
      if (entry.name.startsWith(".")) continue;
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) {
        walk(full);
        continue;
      }
      if (!entry.isFile()) continue;

      let st;
      try {
        st = fs.statSync(full);
      } catch {
        continue;
      }

      totalFiles++;
      totalBytes += st.size;

      const rel = toPosixRel(packDir, full);
      const ext = path.extname(entry.name).toLowerCase();

      if (ext === ".glb") {
        glbByRel.set(rel, { rel, size: st.size, mtimeMs: st.mtimeMs });
        if (st.size > MAX_GLB_BYTES) {
          oversizedGlb.push({
            path: rel,
            sizeMb: Number((st.size / 1048576).toFixed(2)),
          });
        }
      } else if (ext === ".png") {
        const pngWarnings = validateUploadedAsset(full, st.size);
        if (pngWarnings.length > 0) {
          invalidPng.push({
            path: rel,
            reason: pngWarnings.join("；"),
          });
        }
      } else if (TEXT_REF_EXTS.has(ext)) {
        try {
          textContents.push(fs.readFileSync(full, "utf8"));
        } catch {}
      }
    }
  };

  walk(packDir);

  const staleLods = [];
  for (const [rel, lodInfo] of glbByRel.entries()) {
    const dirName = path.posix.dirname(rel);
    const stem = path.posix.basename(rel, path.posix.extname(rel));
    const lodMatch = stem.match(LOD_STEM_RE);
    if (!lodMatch) continue;

    const baseName = `${lodMatch[1]}.glb`;
    const baseRel = dirName === "." ? baseName : `${dirName}/${baseName}`;
    const baseInfo = glbByRel.get(baseRel);
    if (!baseInfo) continue;

    if (baseInfo.mtimeMs - lodInfo.mtimeMs > STALE_LOD_THRESHOLD_MS) {
      staleLods.push({
        basePath: baseRel,
        lodPath: rel,
        baseMtimeMs: Math.round(baseInfo.mtimeMs),
        lodMtimeMs: Math.round(lodInfo.mtimeMs),
      });
    }
  }

  const combinedText = textContents.join("\n");
  const unreferencedGlbs = [];
  for (const rel of glbByRel.keys()) {
    if (!rel.startsWith("assets/models/")) continue;
    const stem = path.posix.basename(rel, path.posix.extname(rel));
    if (LOD_STEM_RE.test(stem)) continue;
    if (!combinedText.includes(stem)) {
      unreferencedGlbs.push(rel);
    }
  }

  oversizedGlb.sort((a, b) => a.path.localeCompare(b.path));
  invalidPng.sort((a, b) => a.path.localeCompare(b.path));
  staleLods.sort((a, b) => a.lodPath.localeCompare(b.lodPath));
  unreferencedGlbs.sort((a, b) => a.localeCompare(b));

  const issueCount =
    oversizedGlb.length +
    invalidPng.length +
    staleLods.length +
    unreferencedGlbs.length;

  return {
    oversizedGlb,
    invalidPng,
    staleLods,
    unreferencedGlbs,
    summary: {
      totalFiles,
      totalBytes,
      issueCount,
    },
  };
}
