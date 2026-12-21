import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const COOKIE_NAME = "lordera_session";
const SESSION_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const USERNAME_RE = /^[a-z0-9][a-z0-9_-]{1,31}$/;

export function hashPassword(password, salt = crypto.randomBytes(16).toString("hex")) {
  const derived = crypto.scryptSync(String(password), salt, 32).toString("hex");
  return `scrypt$${salt}$${derived}`;
}

export function verifyPassword(password, stored) {
  if (!stored || typeof stored !== "string") return false;
  const parts = stored.split("$");
  if (parts.length !== 3 || parts[0] !== "scrypt") return false;
  const [, salt, hashHex] = parts;
  const candidate = crypto.scryptSync(String(password), salt, 32);
  const expected = Buffer.from(hashHex, "hex");
  return candidate.length === expected.length && crypto.timingSafeEqual(candidate, expected);
}

export class AuthStore {
  constructor(usersPath, secret) {
    this.usersPath = usersPath;
    this.secret = secret || crypto.randomBytes(32).toString("hex");
    this.users = [];
    this.invites = [];
    this.#loadOrSeed();
  }

  #loadOrSeed() {
    if (fs.existsSync(this.usersPath)) {
      const raw = JSON.parse(fs.readFileSync(this.usersPath, "utf8").replace(/^\uFEFF/, ""));
      this.users = (Array.isArray(raw.users) ? raw.users : []).map((u) => ({
        status: "active",
        ...u,
      }));
      this.invites = Array.isArray(raw.invites) ? raw.invites : [];
      return;
    }
    this.users = [
      {
        username: "admin",
        displayName: "管理员 (Dev)",
        role: "admin",
        status: "active",
        packs: ["*"],
        passwordHash: hashPassword("lordera123"),
        createdAt: new Date().toISOString(),
      },
      {
        username: "myh",
        displayName: "myh",
        role: "creator",
        status: "active",
        packs: ["friends_myh"],
        passwordHash: hashPassword("myh123456"),
        createdAt: new Date().toISOString(),
      },
      {
        username: "raccoon",
        displayName: "raccoon",
        role: "creator",
        status: "active",
        packs: ["friends_raccoon"],
        passwordHash: hashPassword("raccoon123"),
        createdAt: new Date().toISOString(),
      },
    ];
    this.invites = [];
    this.#save();
  }

  #save() {
    fs.mkdirSync(path.dirname(this.usersPath), { recursive: true });
    fs.writeFileSync(
      this.usersPath,
      JSON.stringify({ users: this.users, invites: this.invites }, null, 2) + "\n",
      "utf8"
    );
  }

  publicUser(u) {
    return {
      username: u.username,
      displayName: u.displayName || u.username,
      role: u.role,
      status: u.status || "active",
      packs: u.packs || [],
      note: u.note || "",
      createdAt: u.createdAt || null,
    };
  }

  listPublic() {
    return this.users.map((u) => this.publicUser(u));
  }

  find(username) {
    return this.users.find((u) => u.username === username) || null;
  }

  authenticate(username, password) {
    const user = this.find(username);
    if (!user || !verifyPassword(password, user.passwordHash)) {
      return { ok: false, error: "用户名或密码错误" };
    }
    if ((user.status || "active") === "pending") {
      return { ok: false, error: "账号正在等待管理员审核，通过后即可登录" };
    }
    return { ok: true, user };
  }

  /**
   * 公开注册：
   * - 填了有效邀请码 → 立即激活并授予邀请码绑定的资源包（支持 autoPack 自动分配 friends_<username>）
   * - 未填邀请码 → 进入待审核队列（pending），等待管理员批准并分配资源包
   */
  register({ username, displayName, password, inviteCode, note }) {
    const clean = String(username || "").trim().toLowerCase();
    if (!USERNAME_RE.test(clean)) {
      throw new Error("用户名需为 2~32 位小写字母或数字开头，仅允许小写字母、数字、_、-");
    }
    if (this.find(clean)) {
      throw new Error(`用户名 ${clean} 已被注册`);
    }
    if (!password || String(password).length < 6) {
      throw new Error("密码至少 6 位");
    }

    const code = String(inviteCode || "").trim().toUpperCase();
    let role = "creator";
    let status = "pending";
    let packs = [];
    let autoPack = null;

    if (code) {
      const inv = this.invites.find((x) => x.code === code);
      if (!inv) throw new Error("邀请码不存在或已失效");
      if (inv.maxUses > 0 && inv.used >= inv.maxUses) {
        throw new Error("该邀请码已达使用次数上限");
      }
      role = inv.role === "admin" ? "admin" : "creator";
      status = "active";
      if (role === "admin") {
        packs = ["*"];
      } else {
        packs = Array.isArray(inv.packs) ? [...inv.packs] : [];
        if (inv.autoPersonalPack) {
          autoPack = `friends_${clean}`;
          if (!packs.includes(autoPack)) packs.push(autoPack);
        }
      }
      inv.used = (inv.used || 0) + 1;
    }

    const created = {
      username: clean,
      displayName: String(displayName || clean).trim().slice(0, 32),
      role,
      status,
      packs,
      note: String(note || "").trim().slice(0, 120),
      passwordHash: hashPassword(password),
      createdAt: new Date().toISOString(),
    };
    this.users.push(created);
    this.#save();
    return { user: created, autoPack };
  }

  approveUser(username, { role = "creator", packs = [] }) {
    const user = this.find(username);
    if (!user) throw new Error("用户不存在");
    user.status = "active";
    user.role = role === "admin" ? "admin" : "creator";
    user.packs = user.role === "admin"
      ? ["*"]
      : Array.from(new Set((Array.isArray(packs) ? packs : []).map((p) => String(p).trim()).filter(Boolean)));
    this.#save();
    return this.publicUser(user);
  }

  changePassword(username, oldPassword, newPassword) {
    const user = this.find(username);
    if (!user) throw new Error("用户不存在");
    if (!verifyPassword(oldPassword, user.passwordHash)) {
      throw new Error("当前密码不正确");
    }
    if (!newPassword || String(newPassword).length < 6) {
      throw new Error("新密码至少 6 位");
    }
    user.passwordHash = hashPassword(newPassword);
    this.#save();
  }

  upsertUser({ username, displayName, role, packs, password, status }) {
    const clean = String(username || "").trim().toLowerCase();
    if (!USERNAME_RE.test(clean)) {
      throw new Error("用户名只允许 2~32 位小写字母、数字、下划线或短横线");
    }
    const cleanRole = role === "admin" ? "admin" : "creator";
    const cleanPacks = cleanRole === "admin"
      ? ["*"]
      : Array.from(new Set((Array.isArray(packs) ? packs : []).map((p) => String(p).trim()).filter(Boolean)));

    const existing = this.find(clean);
    if (existing) {
      if (displayName) existing.displayName = String(displayName).trim();
      existing.role = cleanRole;
      existing.packs = cleanPacks;
      if (status === "active" || status === "pending") existing.status = status;
      if (password && String(password).length >= 6) {
        existing.passwordHash = hashPassword(password);
      }
      this.#save();
      return this.publicUser(existing);
    }
    if (!password || String(password).length < 6) {
      throw new Error("新用户密码至少 6 位");
    }
    const created = {
      username: clean,
      displayName: String(displayName || clean).trim(),
      role: cleanRole,
      status: "active",
      packs: cleanPacks,
      note: "",
      passwordHash: hashPassword(password),
      createdAt: new Date().toISOString(),
    };
    this.users.push(created);
    this.#save();
    return this.publicUser(created);
  }

  deleteUser(username, actorUsername) {
    if (username === actorUsername) throw new Error("不能删除当前登录账号");
    const idx = this.users.findIndex((u) => u.username === username);
    if (idx < 0) throw new Error("用户不存在");
    if (this.users[idx].role === "admin" && this.users.filter((u) => u.role === "admin").length <= 1) {
      throw new Error("至少保留一个管理员账号");
    }
    this.users.splice(idx, 1);
    this.#save();
  }

  // ---- 邀请码管理 ----

  listInvites() {
    return this.invites.map((inv) => ({ ...inv }));
  }

  createInvite({ packs = [], autoPersonalPack = true, maxUses = 5, createdBy = "admin", note = "" }) {
    const code = `LE-${crypto.randomBytes(3).toString("hex").toUpperCase()}`;
    const inv = {
      code,
      role: "creator",
      packs: Array.from(new Set((Array.isArray(packs) ? packs : []).map((p) => String(p).trim()).filter(Boolean))),
      autoPersonalPack: Boolean(autoPersonalPack),
      maxUses: Math.max(0, Number(maxUses) || 0),
      used: 0,
      note: String(note || "").trim().slice(0, 60),
      createdBy,
      createdAt: new Date().toISOString(),
    };
    this.invites.unshift(inv);
    this.#save();
    return inv;
  }

  deleteInvite(code) {
    const clean = String(code || "").trim().toUpperCase();
    const idx = this.invites.findIndex((i) => i.code === clean);
    if (idx < 0) throw new Error("邀请码不存在");
    this.invites.splice(idx, 1);
    this.#save();
  }

  canAccessPack(user, packId) {
    if (!user || (user.status || "active") !== "active") return false;
    if (user.role === "admin" || (user.packs && user.packs.includes("*"))) return true;
    return Array.isArray(user.packs) && user.packs.includes(packId);
  }

  signSession(username) {
    const payload = Buffer.from(
      JSON.stringify({ u: username, exp: Date.now() + SESSION_TTL_MS }),
      "utf8"
    ).toString("base64url");
    const sig = crypto.createHmac("sha256", this.secret).update(payload).digest("base64url");
    return `${payload}.${sig}`;
  }

  verifySession(token) {
    if (!token || typeof token !== "string") return null;
    const dot = token.indexOf(".");
    if (dot <= 0) return null;
    const payload = token.slice(0, dot);
    const sig = token.slice(dot + 1);
    const expected = crypto.createHmac("sha256", this.secret).update(payload).digest("base64url");
    const a = Buffer.from(sig);
    const b = Buffer.from(expected);
    if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null;
    try {
      const data = JSON.parse(Buffer.from(payload, "base64url").toString("utf8"));
      if (!data.u || typeof data.exp !== "number" || Date.now() > data.exp) return null;
      const user = this.find(data.u);
      return user && (user.status || "active") === "active" ? user : null;
    } catch {
      return null;
    }
  }

  sessionFromRequest(req) {
    const cookieHeader = req.headers.cookie || "";
    for (const part of cookieHeader.split(";")) {
      const [k, ...rest] = part.trim().split("=");
      if (k === COOKIE_NAME) {
        return this.verifySession(decodeURIComponent(rest.join("=")));
      }
    }
    return null;
  }

  sessionCookieHeader(token) {
    const maxAge = Math.floor(SESSION_TTL_MS / 1000);
    return `${COOKIE_NAME}=${encodeURIComponent(token)}; Path=/; HttpOnly; SameSite=Lax; Max-Age=${maxAge}`;
  }

  clearCookieHeader() {
    return `${COOKIE_NAME}=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0`;
  }
}
