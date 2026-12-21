import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const PUBLIC_ASSET_EXTS = new Set([".glb", ".png", ".jpg", ".jpeg", ".webp"]);

function readJsonSafe(filePath, fallback) {
  try {
    if (!fs.existsSync(filePath)) return fallback;
    const raw = fs.readFileSync(filePath, "utf8").replace(/^\uFEFF/, "");
    return JSON.parse(raw);
  } catch {
    return fallback;
  }
}

function writeJsonAtomic(filePath, data) {
  fs.mkdirSync(path.dirname(filePath), { recursive: true });
  fs.writeFileSync(filePath, JSON.stringify(data, null, 2) + "\n", "utf8");
}

export function defaultPortalConfig() {
  return {
    siteName: "领主纪元 · LordEra",
    tagline: "硬核科技 × 奇幻领主 × 实时热更新创意工坊的 Minecraft 1.21.1 联机世界",
    serverAddress: "127.0.0.1:25565",
    mcVersion: "Minecraft 1.21.1 · NeoForge 21.1.267",
    modpackUrl: "",
    qqGroup: "",
    githubUrl: "https://github.com/gdyn3280301-ship-it/gdynworld",
    afdianUrl: "https://afdian.com/",
    announcements: [
      {
        id: "ann-1",
        tag: "版本更新",
        date: "2026-12-21",
        title: "领主纪元 0.3.6.4 现已上线：高清 GLB 纹理过滤 & 创意工坊官网",
        summary: "新增 6 档模型纹理各向异性过滤解决远景噪点，支持创意工坊在线 360° 3D 预览，MCP 动态端口零冲突。",
      },
      {
        id: "ann-2",
        tag: "联机玩法",
        date: "2026-12-19",
        title: "机械动力 + 航空学默认集成，自定义 3D 载具与装甲热更新",
        summary: "服务器已内置 Create 6.0.10 + Create Aeronautics + Sable，创作者上传的 GLB 装备与载具无需重启即可全服同步。",
      },
    ],
    supportTiers: [
      {
        id: "tier-explorer",
        name: "星火冒险者",
        price: "¥15",
        period: "一次性 / 月",
        badge: "入门推荐",
        accent: "cyan",
        perks: [
          "专属聊天金色星标与入服欢迎特效",
          "创意工坊 3D 载具基础涂装解锁",
          "优先体验测试服新扩展包与玩法",
        ],
      },
      {
        id: "tier-lord",
        name: "纪元领主",
        price: "¥38",
        period: "一次性 / 月",
        badge: "最受欢迎",
        accent: "blue",
        perks: [
          "包含「星火冒险者」全部权益",
          "阿特拉斯机甲 & 复古拦截机限定流光配色",
          "专属创意工坊作品展示置顶推荐",
          "服务器维护优先排队通道",
        ],
      },
      {
        id: "tier-architect",
        name: "创世构筑师",
        price: "¥88",
        period: "一次性",
        badge: "深度共创",
        accent: "purple",
        perks: [
          "包含「纪元领主」全部权益",
          "申请专属创作者扩展包空间与远程推送权限",
          "官网致谢名单与定制称号铭刻",
        ],
      },
    ],
    guides: [
      {
        id: "player-start",
        category: "player",
        title: "新手 3 步快速进服",
        badge: "必看",
        readTime: "2 分钟",
        summary: "下载客户端整合包、配置内存并加入领主纪元服务器。",
        steps: [
          {
            heading: "第一步：准备游戏环境",
            body: "确认启动器使用 Java 21（推荐 Zulu / Temurin 21），安装 Minecraft 1.21.1 + NeoForge 21.1.267，并将客户端整合包放入 mods 目录。",
          },
          {
            heading: "第二步：分配推荐内存",
            body: "由于包含机械动力、航空学与高清 GLB 渲染，建议客户端至少分配 4GB ~ 6GB 内存。如遇模型远景噪点，可在「领主纪元设置 → 光影与视觉 → 模型纹理过滤」选择 8x 或 16x。",
          },
          {
            heading: "第三步：连接服务器",
            body: "在多人游戏界面点击添加服务器，粘贴首页的服务器地址即可进入。首次进服会自动同步外置脚本与 3D 模型缓存，稍等数秒即可畅玩。",
          },
        ],
      },
      {
        id: "player-controls",
        category: "player",
        title: "特色功能与常用快捷键",
        badge: "玩法",
        readTime: "3 分钟",
        summary: "快速掌握领主纪元设置面板、外置资源刷新与自定义装备操作。",
        steps: [
          {
            heading: "打开领主纪元设置界面",
            body: "在游戏内按 ESC 打开暂停菜单，点击「领主纪元」快捷徽章进入设置，可实时调节光影过滤、FPS 显示、资产更新提示等选项（鼠标悬停在设置行上可查看详细说明）。",
          },
          {
            heading: "强制刷新外置模型与贴图缓存",
            body: "如果遇到某个新推送的模型或贴图没有刷新，可在游戏聊天栏输入以下客户端指令重新拉取：",
            code: "/lordera_client assets reload\n/lordera_client assets reload purge",
          },
          {
            heading: "对比本机与服务器扩展包差异",
            body: "单人与多人表现不一致时，可以运行对比指令查看版本和文件差异：",
            code: "/lordera packs diff",
          },
        ],
      },
      {
        id: "creator-glb",
        category: "creator",
        title: "创作者指南：制作扩展包与 GLB 3D 模型",
        badge: "创作",
        readTime: "5 分钟",
        summary: "了解扩展包目录规范、Blender 导出 GLB 要求以及在线热更新方式。",
        steps: [
          {
            heading: "标准扩展包目录结构",
            body: "每个扩展包放在 packs/<包ID>/ 下，包含清单文件与四大目录：",
            code: "packs/my_pack/\n├── pack.json          # 包名、版本、作者、依赖\n├── server_scripts/    # 服务端逻辑（物品/技能/载具）\n├── client_scripts/    # 客户端渲染、HUD、特效\n├── assets/            # .glb 模型、.png 贴图\n├── vfx/               # 粒子与特效 JSON\n└── lang/              # zh_cn.json / en_us.json",
          },
          {
            heading: "上传与热重载方式",
            body: "登录本网站后点击右上角「进入工作台」，可直接拖拽上传几十 MB 的 .glb 模型或整包 .zip，也可以在网页端在线编辑脚本、做质量检查和一键快照回滚。",
          },
          {
            heading: "游戏内同步指令",
            body: "使用创造附属模组（lordera-creation）的创作者，也可以在游戏内直接同步：",
            code: "/lordera_creation sync pull <包ID>\n/lordera_creation sync upload <包ID>",
          },
        ],
      },
      {
        id: "creator-mcp",
        category: "creator",
        title: "AI 辅助创作：接入本机 MCP 工具",
        badge: "进阶",
        readTime: "3 分钟",
        summary: "让 Claude / Codex / Cursor 等外部 AI 工具直接帮你写脚本、查报错并推送到服务器。",
        steps: [
          {
            heading: "开启客户端 MCP 服务",
            body: "在游戏内打开「领主纪元设置 → MCP 工具」，打开「启用本机服务」（默认端口 0 会自动分配空闲端口，不冲突），然后点击「复制配置」或「复制指南」。",
          },
          {
            heading: "安全提醒",
            body: "配置中的 Bearer 令牌仅限你本机的 AI 客户端使用，切勿粘贴到游戏公屏聊天中。如不慎泄露，请在设置界面点击「重置令牌」。",
          },
        ],
      },
    ],
  };
}

export class PortalStore {
  constructor(portalPath, cdkPath) {
    this.portalPath = portalPath;
    this.cdkPath = cdkPath;
    this.portal = this.#loadPortal();
    this.cdks = this.#loadCdks();
  }

  #loadPortal() {
    const def = defaultPortalConfig();
    const loaded = readJsonSafe(this.portalPath, null);
    if (!loaded || typeof loaded !== "object") {
      writeJsonAtomic(this.portalPath, def);
      return def;
    }
    return {
      ...def,
      ...loaded,
      announcements: Array.isArray(loaded.announcements) ? loaded.announcements : def.announcements,
      supportTiers: Array.isArray(loaded.supportTiers) ? loaded.supportTiers : def.supportTiers,
      guides: Array.isArray(loaded.guides) && loaded.guides.length ? loaded.guides : def.guides,
    };
  }

  #loadCdks() {
    const loaded = readJsonSafe(this.cdkPath, null);
    if (!loaded || !Array.isArray(loaded.codes)) {
      const init = { codes: [] };
      writeJsonAtomic(this.cdkPath, init);
      return init.codes;
    }
    return loaded.codes;
  }

  #savePortal() {
    writeJsonAtomic(this.portalPath, this.portal);
  }

  #saveCdks() {
    writeJsonAtomic(this.cdkPath, { codes: this.cdks });
  }

  getPublicPortal() {
    return this.portal;
  }

  updatePortal(patch = {}) {
    const next = { ...this.portal };
    for (const key of ["siteName", "tagline", "serverAddress", "mcVersion", "modpackUrl", "qqGroup", "githubUrl", "afdianUrl"]) {
      if (typeof patch[key] === "string") {
        next[key] = patch[key].trim().slice(0, 240);
      }
    }
    if (Array.isArray(patch.announcements)) {
      next.announcements = patch.announcements.slice(0, 20).map((a, idx) => ({
        id: String(a.id || `ann-${Date.now()}-${idx}`),
        tag: String(a.tag || "公告").slice(0, 24),
        date: String(a.date || new Date().toISOString().slice(0, 10)).slice(0, 20),
        title: String(a.title || "").trim().slice(0, 120),
        summary: String(a.summary || "").trim().slice(0, 400),
      })).filter((a) => a.title);
    }
    this.portal = next;
    this.#savePortal();
    return this.portal;
  }

  listCdks() {
    return this.cdks;
  }

  createCdks({ rewardName, commandTemplate, count = 1, prefix = "LE" }) {
    const label = String(rewardName || "").trim();
    if (!label) throw new Error("奖励名称不能为空");
    const n = Math.min(50, Math.max(1, Number(count) || 1));
    const pfx = String(prefix || "LE").toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 6) || "LE";
    const cmd = String(commandTemplate || "").trim().slice(0, 300);
    const created = [];
    for (let i = 0; i < n; i++) {
      const seg1 = crypto.randomBytes(2).toString("hex").toUpperCase();
      const seg2 = crypto.randomBytes(2).toString("hex").toUpperCase();
      const code = `${pfx}-${seg1}-${seg2}`;
      const record = {
        code,
        rewardName: label.slice(0, 80),
        commandTemplate: cmd,
        status: "unused",
        createdAt: new Date().toISOString(),
        redeemedBy: null,
        redeemedAt: null,
        deliveryStatus: null,
      };
      this.cdks.unshift(record);
      created.push(record);
    }
    this.#saveCdks();
    return created;
  }

  deleteCdk(code) {
    const target = String(code || "").trim().toUpperCase();
    const before = this.cdks.length;
    this.cdks = this.cdks.filter((c) => c.code !== target);
    if (this.cdks.length === before) throw new Error("兑换码不存在");
    this.#saveCdks();
  }

  async redeemCdk({ code, playerName, rconRunner }) {
    const cleanCode = String(code || "").trim().toUpperCase();
    const cleanPlayer = String(playerName || "").trim();
    if (!cleanCode) throw new Error("请输入兑换码");
    if (!/^[a-zA-Z0-9_]{2,20}$/.test(cleanPlayer)) {
      throw new Error("游戏 ID 格式不正确（仅支持 2-20 位字母、数字、下划线）");
    }
    const entry = this.cdks.find((c) => c.code === cleanCode);
    if (!entry) throw new Error("兑换码无效，请检查是否输入正确");
    if (entry.status !== "unused") {
      throw new Error(`该兑换码已被 ${entry.redeemedBy || "其他玩家"} 使用`);
    }

    let deliveryStatus = "recorded";
    let deliveryNote = "已登记兑换，管理员将在游戏内为你发放";
    if (entry.commandTemplate && typeof rconRunner === "function") {
      const cmd = entry.commandTemplate.replace(/\{player\}/gi, cleanPlayer);
      try {
        await rconRunner(cmd);
        deliveryStatus = "delivered";
        deliveryNote = "奖励已通过服务器自动发放，请留意游戏内背包/聊天提示";
      } catch (err) {
        deliveryStatus = "pending_rcon";
        deliveryNote = `兑换已成功登记，但服务器 RCON 暂未连通（${err.message}），请联系管理员补发`;
      }
    }

    entry.status = "redeemed";
    entry.redeemedBy = cleanPlayer;
    entry.redeemedAt = new Date().toISOString();
    entry.deliveryStatus = deliveryStatus;
    this.#saveCdks();
    return {
      code: entry.code,
      rewardName: entry.rewardName,
      playerName: cleanPlayer,
      deliveryStatus,
      message: deliveryNote,
    };
  }
}

function walkFiles(dir, baseDir, out) {
  if (!fs.existsSync(dir)) return;
  let entries;
  try {
    entries = fs.readdirSync(dir, { withFileTypes: true });
  } catch {
    return;
  }
  for (const ent of entries) {
    if (ent.name.startsWith(".")) continue;
    const full = path.join(dir, ent.name);
    if (ent.isDirectory()) {
      walkFiles(full, baseDir, out);
    } else if (ent.isFile()) {
      let size = 0;
      let mtimeMs = 0;
      try {
        const st = fs.statSync(full);
        size = st.size;
        mtimeMs = st.mtimeMs;
      } catch { /* ignore */ }
      out.push({
        rel: path.relative(baseDir, full).replace(/\\/g, "/"),
        name: ent.name,
        size,
        mtimeMs,
      });
    }
  }
}

function inferTags(packId, files) {
  const joined = `${packId} ${files.map((f) => f.rel).join(" ")}`.toLowerCase();
  const tags = new Set();
  if (/ship|cockpit|interceptor|airship|plane|vehicle|car/.test(joined)) tags.add("载具飞船");
  if (/armor|helmet|wings|body|atlas|suit/.test(joined)) tags.add("装甲装备");
  if (/gun|rifle|pistol|sniper|grenade|tactical|arsenal|weapon|staff|sword/.test(joined)) tags.add("武器装备");
  if (/vfx|shader|magic|spell|orb|beam|divine|boss/.test(joined)) tags.add("特效玩法");
  if (files.some((f) => f.rel.endsWith(".glb"))) tags.add("3D 模型");
  if (tags.size === 0) tags.add("扩展包");
  return [...tags];
}

export function listWorkshopPacks(serverDir) {
  const packsRoot = path.join(serverDir, "gdynworld", "packs");
  if (!fs.existsSync(packsRoot)) return [];
  const dirs = fs.readdirSync(packsRoot, { withFileTypes: true }).filter((d) => d.isDirectory() && !d.name.startsWith("."));
  const items = [];

  for (const dir of dirs) {
    const packDir = path.join(packsRoot, dir.name);
    const meta = readJsonSafe(path.join(packDir, "pack.json"), {});
    const allFiles = [];
    walkFiles(packDir, packDir, allFiles);

    const models = allFiles
      .filter((f) => f.rel.startsWith("assets/") && f.name.toLowerCase().endsWith(".glb"))
      .filter((f) => !/_lod[12]\.glb$/i.test(f.name))
      .sort((a, b) => b.size - a.size)
      .map((f) => ({
        name: f.name.replace(/\.glb$/i, ""),
        fileName: f.name,
        path: f.rel,
        size: f.size,
        url: `/api/public/asset?pack=${encodeURIComponent(dir.name)}&path=${encodeURIComponent(f.rel)}`,
      }));

    const allGlbCount = allFiles.filter((f) => f.rel.startsWith("assets/") && f.name.toLowerCase().endsWith(".glb")).length;

    const icons = allFiles
      .filter((f) => f.rel.startsWith("assets/") && /\.(png|webp|jpg|jpeg)$/i.test(f.name))
      .slice(0, 6)
      .map((f) => ({
        name: f.name,
        path: f.rel,
        url: `/api/public/asset?pack=${encodeURIComponent(dir.name)}&path=${encodeURIComponent(f.rel)}`,
      }));

    const serverScripts = allFiles.filter((f) => f.rel.startsWith("server_scripts/") && f.name.endsWith(".java")).length;
    const clientScripts = allFiles.filter((f) => f.rel.startsWith("client_scripts/") && f.name.endsWith(".java")).length;
    const vfxCount = allFiles.filter((f) => f.rel.startsWith("vfx/") && f.name.endsWith(".json")).length;
    const totalSize = allFiles.reduce((s, f) => s + f.size, 0);
    const updatedAt = allFiles.reduce((m, f) => Math.max(m, f.mtimeMs), 0);

    const authors = Array.isArray(meta.authors)
      ? meta.authors.join(", ")
      : (meta.author || (dir.name === "friends" ? "社区创作者" : "LordEra Team"));

    items.push({
      id: dir.name,
      name: String(meta.name || meta.displayName || dir.name),
      version: String(meta.version || "1.0.0"),
      description: String(
        meta.description ||
        (models.length
          ? `包含 ${models.length} 个高精度 3D 模型与 ${serverScripts + clientScripts} 个联动脚本的服务器扩展包。`
          : `包含 ${serverScripts + clientScripts} 个热更新脚本与自定义内容的扩展包。`)
      ),
      authors,
      tags: inferTags(dir.name, allFiles),
      stats: {
        models: models.length,
        allGlbCount,
        scripts: serverScripts + clientScripts,
        vfx: vfxCount,
        totalFiles: allFiles.length,
        totalSize,
      },
      models,
      icons,
      updatedAt: updatedAt ? new Date(updatedAt).toISOString() : null,
    });
  }

  return items.sort((a, b) => (b.stats.models - a.stats.models) || (b.stats.scripts - a.stats.scripts) || a.id.localeCompare(b.id));
}

export function resolvePublicAssetPath(serverDir, packId, relPath) {
  if (!/^[a-zA-Z0-9_-]{1,64}$/.test(String(packId || ""))) {
    throw new Error("无效的包名");
  }
  const cleanRel = String(relPath || "").replace(/\\/g, "/").replace(/^\/+/, "");
  if (!cleanRel.startsWith("assets/") || cleanRel.includes("..")) {
    throw new Error("仅允许访问公开素材目录");
  }
  const ext = path.extname(cleanRel).toLowerCase();
  if (!PUBLIC_ASSET_EXTS.has(ext)) {
    throw new Error("不支持的公开素材类型");
  }
  const packRoot = path.resolve(serverDir, "gdynworld", "packs", packId);
  const full = path.resolve(packRoot, cleanRel);
  if (!full.startsWith(packRoot + path.sep)) {
    throw new Error("非法路径");
  }
  if (!fs.existsSync(full) || !fs.statSync(full).isFile()) {
    throw new Error("素材不存在");
  }
  return { full, ext };
}
