import { enhanceCodeEditor } from "/code-editor.js";
import { disposeGlbViewer, openGlbViewer } from "/glb-viewer.js";
import { collectDroppedEntries, renderAuditHtml } from "/pack-tools.js";
import { initPortal, refreshPortalData, setPortalUser } from "/portal.js";

const $ = (id) => document.getElementById(id);

const state = {
  user: null,
  activeTab: "dashboard",
  packs: [],
  currentPack: null,
  currentPath: "",
  currentEntries: [],
  logLines: [],
  logFilter: "ALL",
  logSource: null,
  editing: null,
  editorCtrl: null,
  allPacksForAdmin: [],
};

function fmtBytes(n) {
  if (!n) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  let v = n, i = 0;
  while (v >= 1024 && i < units.length - 1) { v /= 1024; i++; }
  return `${v.toFixed(i === 0 ? 0 : 2)} ${units[i]}`;
}

function toast(msg, ms = 3400) {
  const el = $("toast");
  el.textContent = msg;
  el.classList.remove("hidden");
  clearTimeout(toast._t);
  toast._t = setTimeout(() => el.classList.add("hidden"), ms);
}

async function api(url, opts = {}) {
  const res = await fetch(url, {
    credentials: "same-origin",
    headers: { "Content-Type": "application/json", ...(opts.headers || {}) },
    ...opts,
  });
  const data = await res.json().catch(() => ({ ok: false, error: `HTTP ${res.status}` }));
  if (!res.ok || !data.ok) {
    throw new Error(data.error || `请求失败 (${res.status})`);
  }
  return data;
}

// ---- 登录 / 注册切换与认证 ----

function switchAuthTab(mode) {
  const isLogin = mode === "login";
  $("tab-btn-login").classList.toggle("active", isLogin);
  $("tab-btn-register").classList.toggle("active", !isLogin);
  $("login-form").classList.toggle("hidden", !isLogin);
  $("register-form").classList.toggle("hidden", isLogin);
  $("auth-heading").textContent = isLogin ? "欢迎回来" : "创建新账号";
  $("auth-desc").textContent = isLogin ? "登录你的创作者或管理员账号" : "填邀请码可秒激活并自动开通专属资源包";
  $("login-error").classList.add("hidden");
  $("reg-error").classList.add("hidden");
  $("reg-success").classList.add("hidden");
}

document.querySelectorAll(".pw-toggle").forEach((btn) => {
  btn.addEventListener("click", () => {
    const input = $(btn.dataset.target);
    if (!input) return;
    const showing = input.type === "text";
    input.type = showing ? "password" : "text";
    btn.textContent = showing ? "显示" : "隐藏";
  });
});

document.addEventListener("keydown", (e) => {
  if (e.key === "Escape") {
    ["editor-modal", "preview-modal", "glb-modal", "audit-modal", "snapshot-modal", "template-modal", "user-modal", "invite-modal", "pw-modal"].forEach((id) => {
      $(id)?.classList.add("hidden");
    });
    disposeGlbViewer();
    if ($("preview-body")) $("preview-body").innerHTML = "";
  }
});

$("tab-btn-login").addEventListener("click", () => switchAuthTab("login"));
$("tab-btn-register").addEventListener("click", () => switchAuthTab("register"));

function showPortal() {
  if (state.logSource) { state.logSource.close(); state.logSource = null; }
  $("app-view").classList.add("hidden");
  $("login-view").classList.add("hidden");
  $("portal-view").classList.remove("hidden");
  refreshPortalData();
}

async function bootstrap() {
  initPortal({
    onRequestLogin: (mode) => showLogin(mode),
    onEnterStudio: () => {
      if (state.user) enterApp(state.user);
      else showLogin("login");
    },
  });
  $("btn-back-portal-login")?.addEventListener("click", () => showPortal());
  $("btn-back-portal-app")?.addEventListener("click", () => showPortal());
  try {
    const { user } = await api("/api/auth/me");
    state.user = user;
    setPortalUser(user);
  } catch {
    state.user = null;
    setPortalUser(null);
  }
  showPortal();
}

function showLogin(mode = "login") {
  if (state.logSource) { state.logSource.close(); state.logSource = null; }
  $("portal-view").classList.add("hidden");
  $("app-view").classList.add("hidden");
  $("login-view").classList.remove("hidden");
  switchAuthTab(mode);
}

function enterApp(user) {
  state.user = user;
  setPortalUser(user);
  $("portal-view").classList.add("hidden");
  $("login-view").classList.add("hidden");
  $("app-view").classList.remove("hidden");
  const display = user.displayName || user.username;
  $("me-name").textContent = display;
  $("me-avatar").textContent = display.slice(0, 1).toUpperCase();
  const h = new Date().getHours();
  const greet = h < 6 ? "夜深了" : h < 12 ? "早上好" : h < 18 ? "下午好" : "晚上好";
  if ($("greeting-title")) $("greeting-title").textContent = `${greet}，${display}`;
  $("me-role").textContent = user.role === "admin"
    ? "管理员 · 全部权限"
    : `创作者 · ${(user.packs || []).join(", ") || "未分配包"}`;
  document.querySelectorAll(".admin-only").forEach((el) => {
    el.classList.toggle("hidden", user.role !== "admin");
  });
  switchTab("dashboard");
  refreshStatus();
  loadPacks();
  if (user.role === "admin") loadUsers();
}

$("login-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  $("login-error").classList.add("hidden");
  try {
    const { user } = await api("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ username: $("login-user").value, password: $("login-pass").value }),
    });
    $("login-pass").value = "";
    enterApp(user);
  } catch (err) {
    $("login-error").textContent = err.message;
    $("login-error").classList.remove("hidden");
  }
});

$("register-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  $("reg-error").classList.add("hidden");
  $("reg-success").classList.add("hidden");
  const p1 = $("reg-pass").value;
  const p2 = $("reg-pass2").value;
  if (p1 !== p2) {
    $("reg-error").textContent = "两次输入的密码不一致";
    $("reg-error").classList.remove("hidden");
    return;
  }
  try {
    const res = await api("/api/auth/register", {
      method: "POST",
      body: JSON.stringify({
        username: $("reg-user").value,
        displayName: $("reg-display").value,
        password: p1,
        inviteCode: $("reg-invite").value,
        note: $("reg-note").value,
      }),
    });
    $("register-form").reset();
    if (res.status === "active" && res.user) {
      enterApp(res.user);
      toast(res.autoPack ? `注册成功！已自动为你创建专属包 ${res.autoPack}` : "注册成功，欢迎进入管理台！");
    } else {
      $("reg-success").textContent = res.message || "注册申请已提交，等待管理员审核通过后即可登录。";
      $("reg-success").classList.remove("hidden");
    }
  } catch (err) {
    $("reg-error").textContent = err.message;
    $("reg-error").classList.remove("hidden");
  }
});

$("btn-logout").addEventListener("click", async () => {
  await api("/api/auth/logout", { method: "POST" }).catch(() => {});
  state.user = null;
  setPortalUser(null);
  showPortal();
});

// ---- 修改自己密码 ----

$("btn-change-pw").addEventListener("click", () => {
  $("pw-form").reset();
  $("pw-modal").classList.remove("hidden");
});
$("pw-modal-close").addEventListener("click", () => $("pw-modal").classList.add("hidden"));
$("pw-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const n1 = $("pw-new").value;
  const n2 = $("pw-new2").value;
  if (n1 !== n2) return toast("两次输入的新密码不一致");
  try {
    await api("/api/auth/password", {
      method: "POST",
      body: JSON.stringify({ oldPassword: $("pw-old").value, newPassword: n1 }),
    });
    $("pw-modal").classList.add("hidden");
    toast("密码已更新");
  } catch (err) {
    toast(err.message);
  }
});

// ---- 导航切换 ----

const TAB_META = {
  dashboard: ["仪表盘", "运行状态与快捷指令"],
  packs: ["资源包与上传", "HTTP 直传大文件，不卡游戏通道"],
  console: ["实时日志与控制台", "SSE 实时日志流与 RCON 终端"],
  users: ["账号与邀请码", "注册审核、邀请码与分包权限隔离"],
  deploy: ["部署与配置", "RCON 配置与二期能力规划"],
};

function switchTab(tab) {
  state.activeTab = tab;
  const [title, sub] = TAB_META[tab] || [tab, ""];
  $("page-title").textContent = title;
  $("page-sub").textContent = sub;
  document.querySelectorAll(".nav-item").forEach((b) => b.classList.toggle("active", b.dataset.tab === tab));
  document.querySelectorAll(".tab-panel").forEach((p) => p.classList.toggle("hidden", p.id !== `tab-${tab}`));
  if (tab === "console") ensureLogStream();
  if (tab === "users" && state.user?.role === "admin") loadUsers();
  if (tab === "deploy" && state.user?.role === "admin") loadOpsOverview();
}

document.querySelectorAll(".nav-item").forEach((btn) => {
  btn.addEventListener("click", () => switchTab(btn.dataset.tab));
});

// ---- 仪表盘 & RCON ----

async function refreshStatus() {
  try {
    const s = await api("/api/status");
    const badge = $("rcon-badge");
    if (s.rcon.online) {
      badge.className = "status-pill ok";
      badge.querySelector("span").textContent = "RCON 在线";
    } else if (s.rcon.configured) {
      badge.className = "status-pill warn";
      badge.querySelector("span").textContent = "RCON 离线";
    } else {
      badge.className = "status-pill muted";
      badge.querySelector("span").textContent = "RCON 未配置";
    }
    $("stat-rcon").textContent = s.rcon.online ? "在线" : (s.rcon.configured ? "离线" : "未开启");
    $("stat-rcon-sub").textContent = s.rcon.message;
    $("stat-packs").textContent = `${s.packs.count} 个包`;
    $("stat-packs-sub").textContent = `${s.packs.files} 个文件 · ${fmtBytes(s.packs.bytes)}`;
    $("stat-mem").textContent = `${s.host.freeMemMb} MB`;
    $("stat-mem-sub").textContent = `总计 ${s.host.totalMemMb} MB · ${s.host.hostname}`;
    const usedPct = s.host.totalMemMb > 0 ? Math.round(((s.host.totalMemMb - s.host.freeMemMb) / s.host.totalMemMb) * 100) : 0;
    if ($("stat-mem-bar")) $("stat-mem-bar").style.width = `${Math.min(100, Math.max(0, usedPct))}%`;
    $("stat-upload").textContent = `${s.limits.maxUploadMb} MB`;
    $("stat-dir").textContent = s.serverDir;
  } catch (err) {
    toast(`状态获取失败: ${err.message}`);
  }
}

async function runCommand(cmd, outEl = null) {
  try {
    const res = await api("/api/server/command", {
      method: "POST",
      body: JSON.stringify({ command: cmd }),
    });
    const text = res.output?.trim() || "(已执行，无文本返回)";
    toast(`已执行 /${cmd}`);
    if (outEl) {
      outEl.textContent = `> /${cmd}\n${text}`;
      outEl.classList.remove("hidden");
    }
    return text;
  } catch (err) {
    toast(err.message, 4500);
    if (outEl) {
      outEl.textContent = `> /${cmd}\n[错误] ${err.message}`;
      outEl.classList.remove("hidden");
    }
  }
}

$("btn-quick-reload").addEventListener("click", () => runCommand("lordera scripts reload", $("quick-cmd-out")));
$("btn-pack-reload").addEventListener("click", () => runCommand("lordera scripts reload"));
$("btn-refresh-status").addEventListener("click", refreshStatus);
$("btn-go-packs")?.addEventListener("click", () => switchTab("packs"));
$("btn-go-console")?.addEventListener("click", () => switchTab("console"));
document.querySelectorAll("[data-cmd]").forEach((btn) => {
  btn.addEventListener("click", () => runCommand(btn.dataset.cmd, $("quick-cmd-out")));
});
document.querySelectorAll(".chip[data-fill]").forEach((chip) => {
  chip.addEventListener("click", () => {
    $("cmd-input").value = chip.dataset.fill;
    $("cmd-input").focus();
  });
});

// ---- 资源包与 HTTP 流式上传 ----

function fileTypeBadge(entry) {
  if (entry.isDir) return `<span class="badge">目录</span>`;
  switch (entry.ext) {
    case ".glb": return `<span class="badge badge-purple">3D GLB</span>`;
    case ".java": return `<span class="badge badge-amber">Java 脚本</span>`;
    case ".fsh":
    case ".vsh":
    case ".glsl": return `<span class="badge badge-cyan">Shader</span>`;
    case ".png":
    case ".jpg": return `<span class="badge badge-ok">贴图</span>`;
    case ".ogg":
    case ".wav": return `<span class="badge badge-cyan">音效</span>`;
    case ".json": return `<span class="badge">JSON</span>`;
    default: return `<span class="badge">${entry.ext || "文件"}</span>`;
  }
}

async function loadPacks() {
  try {
    const { packs } = await api("/api/packs");
    state.packs = packs;
    const list = $("pack-list");
    list.innerHTML = "";
    if (packs.length === 0) {
      list.innerHTML = `<div class="muted" style="font-size:12.5px;">暂无可访问的资源包，请联系管理员分配。</div>`;
      return;
    }
    for (const p of packs) {
      const btn = document.createElement("button");
      btn.className = `pack-item${state.currentPack === p.id ? " active" : ""}`;
      btn.innerHTML = `<div><strong>${p.id}</strong></div><div class="pack-item-meta">${p.files} 文件 · ${fmtBytes(p.bytes)}</div>`;
      btn.addEventListener("click", () => openDir(p.id, ""));
      list.appendChild(btn);
    }
    if (!state.currentPack && packs.length > 0) {
      openDir(packs[0].id, "");
    }
  } catch (err) {
    toast(`加载资源包失败: ${err.message}`);
  }
}

async function openDir(packId, relPath) {
  state.currentPack = packId;
  state.currentPath = relPath;
  document.querySelectorAll(".pack-item").forEach((el) => {
    el.classList.toggle("active", el.querySelector("strong")?.textContent === packId);
  });
  try {
    const data = await api(`/api/packs/tree?pack=${encodeURIComponent(packId)}&path=${encodeURIComponent(relPath)}`);
    state.currentEntries = data.entries || [];
    renderBreadcrumb(packId, data.path);
    renderFiles(state.currentEntries);
  } catch (err) {
    toast(`打开目录失败: ${err.message}`);
  }
}

function renderBreadcrumb(packId, relPath) {
  const bc = $("breadcrumb");
  bc.innerHTML = "";
  const root = document.createElement("span");
  root.className = "crumb mono";
  root.textContent = packId;
  root.onclick = () => openDir(packId, "");
  bc.appendChild(root);

  if (relPath) {
    let acc = "";
    for (const seg of relPath.split("/")) {
      acc = acc ? `${acc}/${seg}` : seg;
      const slash = document.createElement("span");
      slash.className = "muted";
      slash.textContent = "/";
      bc.appendChild(slash);
      const c = document.createElement("span");
      c.className = "crumb mono";
      c.textContent = seg;
      const target = acc;
      c.onclick = () => openDir(packId, target);
      bc.appendChild(c);
    }
  }
}

function openMediaPreview(packId, entry) {
  const rawUrl = `/api/packs/raw?pack=${encodeURIComponent(packId)}&path=${encodeURIComponent(entry.path)}&t=${Date.now()}`;
  $("preview-title").textContent = `${packId}/${entry.path}`;
  const body = $("preview-body");
  if (entry.ext === ".png" || entry.ext === ".jpg") {
    body.innerHTML = `<img class="preview-img" src="${rawUrl}" alt="${entry.name}" />`;
  } else if (entry.ext === ".ogg" || entry.ext === ".wav") {
    body.innerHTML = `<audio controls autoplay src="${rawUrl}" style="width:100%;"></audio>`;
  }
  $("preview-modal").classList.remove("hidden");
}

$("preview-close").addEventListener("click", () => {
  $("preview-body").innerHTML = "";
  $("preview-modal").classList.add("hidden");
});

function openGlbModal(packId, entry) {
  const rawUrl = `/api/packs/raw?pack=${encodeURIComponent(packId)}&path=${encodeURIComponent(entry.path)}&t=${Date.now()}`;
  const stem = entry.path.replace(/_lod[12]\.glb$/i, "").replace(/\.glb$/i, "");
  const byPath = new Set(state.currentEntries.map((x) => x.path));
  const lodUrls = [];
  for (const [label, candidate] of [
    ["LOD0", `${stem}.glb`],
    ["LOD1", `${stem}_lod1.glb`],
    ["LOD2", `${stem}_lod2.glb`],
  ]) {
    if (byPath.has(candidate)) {
      lodUrls.push({
        label,
        url: `/api/packs/raw?pack=${encodeURIComponent(packId)}&path=${encodeURIComponent(candidate)}&t=${Date.now()}`,
      });
    }
  }
  $("glb-title").textContent = `${packId}/${entry.path}`;
  $("glb-modal").classList.remove("hidden");
  openGlbViewer($("glb-container"), { packId, relPath: entry.path, rawUrl, lodUrls });
}

$("glb-close").addEventListener("click", () => {
  disposeGlbViewer();
  $("glb-modal").classList.add("hidden");
});

function renderFiles(entries) {
  const tbody = $("file-tbody");
  tbody.innerHTML = "";
  if (entries.length === 0) {
    tbody.innerHTML = `<tr><td colspan="5" class="muted">目录为空，可直接拖入文件或整个文件夹上传</td></tr>`;
    return;
  }
  for (const e of entries) {
    const tr = document.createElement("tr");
    const isMedia = !e.isDir && (e.ext === ".png" || e.ext === ".jpg" || e.ext === ".ogg" || e.ext === ".wav");
    const isGlb = !e.isDir && e.ext === ".glb";

    const nameTd = document.createElement("td");
    const link = document.createElement("span");
    link.className = "file-link mono";
    link.textContent = e.isDir ? `📁 ${e.name}/` : e.name;
    link.onclick = () => {
      if (e.isDir) openDir(state.currentPack, e.path);
      else if (e.editable) openEditor(state.currentPack, e.path);
      else if (isGlb) openGlbModal(state.currentPack, e);
      else if (isMedia) openMediaPreview(state.currentPack, e);
    };
    nameTd.appendChild(link);

    const typeTd = document.createElement("td");
    typeTd.innerHTML = fileTypeBadge(e);

    const sizeTd = document.createElement("td");
    sizeTd.className = "mono";
    sizeTd.textContent = e.isDir ? "-" : fmtBytes(e.size);

    const timeTd = document.createElement("td");
    timeTd.className = "muted";
    timeTd.textContent = new Date(e.mtimeMs).toLocaleString();

    const actTd = document.createElement("td");
    actTd.style.textAlign = "right";
    if (e.editable) {
      const editBtn = document.createElement("button");
      editBtn.className = "btn btn-ghost btn-xs";
      editBtn.textContent = "编辑";
      editBtn.onclick = () => openEditor(state.currentPack, e.path);
      actTd.appendChild(editBtn);
    } else if (isGlb) {
      const glbBtn = document.createElement("button");
      glbBtn.className = "btn btn-ghost btn-xs";
      glbBtn.textContent = "3D 预览";
      glbBtn.onclick = () => openGlbModal(state.currentPack, e);
      actTd.appendChild(glbBtn);
    } else if (isMedia) {
      const prevBtn = document.createElement("button");
      prevBtn.className = "btn btn-ghost btn-xs";
      prevBtn.textContent = "预览";
      prevBtn.onclick = () => openMediaPreview(state.currentPack, e);
      actTd.appendChild(prevBtn);
    }
    const renBtn = document.createElement("button");
    renBtn.className = "btn btn-ghost btn-xs";
    renBtn.style.marginLeft = "6px";
    renBtn.textContent = "重命名";
    renBtn.onclick = async () => {
      const nextName = prompt("输入新的相对路径或文件名：", e.path);
      if (!nextName || nextName === e.path) return;
      try {
        await api("/api/packs/rename", { method: "POST", body: JSON.stringify({ pack: state.currentPack, from: e.path, to: nextName }) });
        toast("已重命名");
        openDir(state.currentPack, state.currentPath);
      } catch (err) { toast(err.message); }
    };
    actTd.appendChild(renBtn);

    const delBtn = document.createElement("button");
    delBtn.className = "btn btn-danger btn-xs";
    delBtn.style.marginLeft = "6px";
    delBtn.textContent = "删除";
    delBtn.onclick = async () => {
      if (!confirm(`确定删除 ${state.currentPack}/${e.path} 吗？`)) return;
      try {
        await api(`/api/packs/file?pack=${encodeURIComponent(state.currentPack)}&path=${encodeURIComponent(e.path)}`, { method: "DELETE" });
        toast("已删除");
        openDir(state.currentPack, state.currentPath);
      } catch (err) {
        toast(err.message);
      }
    };
    actTd.appendChild(delBtn);

    tr.append(nameTd, typeTd, sizeTd, timeTd, actTd);
    tbody.appendChild(tr);
  }
}

async function uploadEntries(items) {
  if (!state.currentPack) return toast("请先选择左侧资源包");
  if (!items || items.length === 0) return;

  const wrap = $("upload-progress-wrap");
  const text = $("upload-progress-text");
  const pctEl = $("upload-progress-pct");
  const bar = $("upload-progress-bar");
  wrap.classList.remove("hidden");
  const warningsAll = [];

  for (let i = 0; i < items.length; i++) {
    const { file, relPath } = items[i];
    const cleanRel = String(relPath || file.name).replace(/^\/+/, "");
    const targetRel = state.currentPath ? `${state.currentPath}/${cleanRel}` : cleanRel;
    try {
      const res = await uploadSingle(state.currentPack, targetRel, file, (pct) => {
        text.textContent = `正在上传 (${i + 1}/${items.length}) ${cleanRel} (${fmtBytes(file.size)})`;
        pctEl.textContent = `${pct}%`;
        bar.style.width = `${pct}%`;
      });
      if (res.warnings?.length) warningsAll.push(`${cleanRel}: ${res.warnings.join("；")}`);
    } catch (err) {
      toast(`上传失败 ${cleanRel}: ${err.message}`, 5000);
    }
  }
  wrap.classList.add("hidden");
  bar.style.width = "0%";
  if (warningsAll.length > 0) {
    toast(`已上传，校验警告: ${warningsAll.join(" | ")}`, 7000);
  } else {
    toast(`成功上传 ${items.length} 个文件`);
  }
  openDir(state.currentPack, state.currentPath);
  loadPacks();
}

function uploadSingle(packId, relPath, file, onProgress) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open("POST", `/api/packs/upload?pack=${encodeURIComponent(packId)}&path=${encodeURIComponent(relPath)}`);
    xhr.withCredentials = true;
    xhr.upload.onprogress = (ev) => {
      if (ev.lengthComputable) onProgress(Math.round((ev.loaded / ev.total) * 100));
    };
    xhr.onload = () => {
      try {
        const data = JSON.parse(xhr.responseText);
        if (xhr.status >= 200 && xhr.status < 300 && data.ok) resolve(data);
        else reject(new Error(data.error || `HTTP ${xhr.status}`));
      } catch {
        reject(new Error(`HTTP ${xhr.status}`));
      }
    };
    xhr.onerror = () => reject(new Error("网络中断"));
    xhr.send(file);
  });
}

$("file-input").addEventListener("change", (e) => {
  const items = Array.from(e.target.files || []).map((file) => ({ file, relPath: file.name }));
  uploadEntries(items);
  e.target.value = "";
});

$("zip-input").addEventListener("change", async (e) => {
  const file = e.target.files?.[0];
  e.target.value = "";
  if (!file || !state.currentPack) return;
  const wrap = $("upload-progress-wrap");
  const text = $("upload-progress-text");
  const pctEl = $("upload-progress-pct");
  const bar = $("upload-progress-bar");
  wrap.classList.remove("hidden");
  try {
    const res = await new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open("POST", `/api/packs/upload-zip?pack=${encodeURIComponent(state.currentPack)}&dir=${encodeURIComponent(state.currentPath)}`);
      xhr.withCredentials = true;
      xhr.upload.onprogress = (ev) => {
        if (ev.lengthComputable) {
          const pct = Math.round((ev.loaded / ev.total) * 100);
          text.textContent = `正在上传并解压 ZIP: ${file.name}`;
          pctEl.textContent = `${pct}%`;
          bar.style.width = `${pct}%`;
        }
      };
      xhr.onload = () => {
        try {
          const d = JSON.parse(xhr.responseText);
          if (xhr.status >= 200 && xhr.status < 300 && d.ok) resolve(d);
          else reject(new Error(d.error || `HTTP ${xhr.status}`));
        } catch { reject(new Error(`HTTP ${xhr.status}`)); }
      };
      xhr.onerror = () => reject(new Error("网络中断"));
      xhr.send(file);
    });
    toast(`ZIP 解压完成：共导入 ${res.extractedCount} 个文件${res.warnings?.length ? `（${res.warnings.length} 条校验提醒）` : ""}`, 5000);
    openDir(state.currentPack, state.currentPath);
    loadPacks();
  } catch (err) {
    toast(`ZIP 导入失败: ${err.message}`, 5000);
  } finally {
    wrap.classList.add("hidden");
    bar.style.width = "0%";
  }
});

$("btn-mkdir").addEventListener("click", async () => {
  if (!state.currentPack) return toast("请先选择资源包");
  const name = prompt("新建文件夹名称（相对于当前目录）：");
  if (!name) return;
  const target = state.currentPath ? `${state.currentPath}/${name}` : name;
  try {
    await api("/api/packs/mkdir", { method: "POST", body: JSON.stringify({ pack: state.currentPack, path: target }) });
    toast("文件夹已创建");
    openDir(state.currentPack, state.currentPath);
  } catch (err) { toast(err.message); }
});

$("btn-new-template").addEventListener("click", () => {
  if (!state.currentPack) return toast("请先选择资源包");
  $("template-form").reset();
  $("tpl-path").value = state.currentPath ? `${state.currentPath}/NewScript.java` : "server_scripts/items/NewItem.java";
  $("template-modal").classList.remove("hidden");
});
$("template-close").addEventListener("click", () => $("template-modal").classList.add("hidden"));
$("tpl-kind").addEventListener("change", () => {
  const k = $("tpl-kind").value;
  $("tpl-path").value = k === "item" ? "server_scripts/items/NewItem.java"
    : k === "client" ? "client_scripts/hud/NewHudClient.java"
    : k === "rule" ? "server_scripts/rules/NewRule.java"
    : "shaders/new_effect.fsh";
});
$("template-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const rel = $("tpl-path").value.trim();
  const kind = $("tpl-kind").value;
  try {
    await api("/api/packs/template", { method: "POST", body: JSON.stringify({ pack: state.currentPack, path: rel, kind }) });
    $("template-modal").classList.add("hidden");
    toast("模板已创建");
    openDir(state.currentPack, state.currentPath);
    openEditor(state.currentPack, rel);
  } catch (err) { toast(err.message); }
});

$("btn-audit-pack").addEventListener("click", async () => {
  if (!state.currentPack) return toast("请先选择资源包");
  try {
    const { audit } = await api(`/api/packs/audit?pack=${encodeURIComponent(state.currentPack)}`);
    $("audit-title").textContent = `资源包体检 · ${state.currentPack}`;
    $("audit-body").innerHTML = renderAuditHtml(audit);
    $("audit-modal").classList.remove("hidden");
  } catch (err) { toast(err.message); }
});
$("audit-close").addEventListener("click", () => $("audit-modal").classList.add("hidden"));

async function openSnapshotsModal() {
  if (!state.currentPack) return toast("请先选择资源包");
  $("snapshot-title").textContent = `硬链接快照 · ${state.currentPack}`;
  $("snapshot-modal").classList.remove("hidden");
  try {
    const { snapshots } = await api(`/api/packs/snapshots?pack=${encodeURIComponent(state.currentPack)}`);
    const body = $("snapshot-body");
    if (!snapshots.length) {
      body.innerHTML = `<div class="muted">暂无快照，点右上角「+ 立即拍快照」或在导入 ZIP 时会自动保存。</div>`;
      return;
    }
    body.innerHTML = "";
    for (const s of snapshots) {
      const row = document.createElement("div");
      row.className = "pending-item";
      row.style.marginBottom = "8px";
      row.innerHTML = `
        <div class="pending-meta">
          <strong class="mono">${s.id}</strong>
          <div class="pending-note">${s.actor} · ${s.reason || "manual"} · ${s.fileCount} 文件 (${fmtBytes(s.totalBytes)}) · ${new Date(s.createdAt).toLocaleString()}</div>
        </div>
      `;
      const btn = document.createElement("button");
      btn.className = "btn btn-secondary btn-xs";
      btn.textContent = "回滚到此版本";
      btn.onclick = async () => {
        if (!confirm(`确定将 ${state.currentPack} 回滚到快照 ${s.id}？（回滚前会自动拍一份安全快照）`)) return;
        try {
          const r = await api("/api/packs/rollback", { method: "POST", body: JSON.stringify({ pack: state.currentPack, snapshotId: s.id }) });
          toast(`已回滚（恢复 ${r.restoredFiles} 个文件），记得点热重载生效`);
          openDir(state.currentPack, "");
          openSnapshotsModal();
        } catch (err) { toast(err.message); }
      };
      row.appendChild(btn);
      body.appendChild(row);
    }
  } catch (err) { toast(err.message); }
}

$("btn-snapshots").addEventListener("click", openSnapshotsModal);
$("snapshot-close").addEventListener("click", () => $("snapshot-modal").classList.add("hidden"));
$("btn-create-snapshot").addEventListener("click", async () => {
  if (!state.currentPack) return;
  const reason = prompt("快照备注（选填）：", "manual") ?? "manual";
  try {
    await api("/api/packs/snapshots", { method: "POST", body: JSON.stringify({ pack: state.currentPack, reason }) });
    toast("快照已保存");
    openSnapshotsModal();
  } catch (err) { toast(err.message); }
});

$("btn-refresh-packs").addEventListener("click", loadPacks);

const dz = $("dropzone");
dz.addEventListener("dragover", (e) => { e.preventDefault(); dz.classList.add("dragover"); });
dz.addEventListener("dragleave", () => dz.classList.remove("dragover"));
dz.addEventListener("drop", async (e) => {
  e.preventDefault();
  dz.classList.remove("dragover");
  const entries = await collectDroppedEntries(e.dataTransfer);
  uploadEntries(entries);
});

// ---- 文本编辑器（行号 + Ctrl+S + 热重载诊断） ----

state.editorCtrl = enhanceCodeEditor($("editor-area"), $("editor-gutter"), $("editor-status"), () => saveEditor(false));

async function openEditor(packId, relPath) {
  try {
    const data = await api(`/api/packs/file?pack=${encodeURIComponent(packId)}&path=${encodeURIComponent(relPath)}`);
    state.editing = { packId, relPath };
    $("editor-title").textContent = `${packId}/${relPath}`;
    $("editor-area").value = data.content;
    $("editor-diag").classList.add("hidden");
    $("editor-modal").classList.remove("hidden");
    state.editorCtrl?.refresh();
  } catch (err) {
    toast(err.message);
  }
}

async function saveEditor(alsoReload) {
  if (!state.editing) return;
  try {
    await api("/api/packs/file", {
      method: "PUT",
      body: JSON.stringify({
        pack: state.editing.packId,
        path: state.editing.relPath,
        content: $("editor-area").value,
      }),
    });
    toast("已保存");
    if (alsoReload) {
      const out = await runCommand("lordera scripts reload");
      if (out) {
        $("editor-diag").textContent = out;
        $("editor-diag").classList.remove("hidden");
      }
    }
  } catch (err) {
    toast(err.message);
  }
}

$("editor-close").addEventListener("click", () => $("editor-modal").classList.add("hidden"));
$("editor-save").addEventListener("click", () => saveEditor(false));
$("editor-save-reload").addEventListener("click", () => saveEditor(true));

// ---- 实时日志（SSE） ----

function renderLogs() {
  const box = $("log-box");
  const f = state.logFilter;
  const filtered = state.logLines.filter((l) => {
    if (f === "WARN") return /\/WARN\]|\/ERROR\]|Exception/i.test(l);
    if (f === "SYNC") return /\[Sync\]|ScriptRuntime|ClientScriptSync|AssetSync|VfxDefs/i.test(l);
    return true;
  });
  box.innerHTML = "";
  for (const line of filtered.slice(-400)) {
    const div = document.createElement("div");
    if (/\/ERROR\]|Exception/i.test(line)) div.className = "log-err";
    else if (/\/WARN\]/i.test(line)) div.className = "log-warn";
    else if (/\[Sync\]|ScriptRuntime|AssetSync/i.test(line)) div.className = "log-sync";
    div.textContent = line;
    box.appendChild(div);
  }
  box.scrollTop = box.scrollHeight;
}

async function ensureLogStream() {
  if (state.logLines.length === 0) {
    try {
      const { lines } = await api("/api/logs/tail");
      state.logLines = lines;
      renderLogs();
    } catch {}
  }
  if (state.logSource) return;
  const es = new EventSource("/api/logs/stream");
  state.logSource = es;
  es.onopen = () => {
    $("sse-status").className = "status-pill ok";
    $("sse-status").querySelector("span").textContent = "实时流已连接";
  };
  es.onmessage = (ev) => {
    try {
      const { lines } = JSON.parse(ev.data);
      if (Array.isArray(lines)) {
        state.logLines.push(...lines);
        if (state.logLines.length > 800) state.logLines = state.logLines.slice(-600);
        renderLogs();
      }
    } catch {}
  };
  es.onerror = () => {
    $("sse-status").className = "status-pill warn";
    $("sse-status").querySelector("span").textContent = "重连中...";
  };
}

document.querySelectorAll(".filter-btn").forEach((b) => {
  b.addEventListener("click", () => {
    state.logFilter = b.dataset.filter;
    document.querySelectorAll(".filter-btn").forEach((x) => x.classList.toggle("active", x === b));
    renderLogs();
  });
});

$("btn-clear-log").addEventListener("click", () => { state.logLines = []; renderLogs(); });
$("cmd-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const cmd = $("cmd-input").value.trim();
  if (!cmd) return;
  $("cmd-input").value = "";
  const out = await runCommand(cmd);
  if (out) {
    state.logLines.push(`[RCON > /${cmd}] ${out}`);
    renderLogs();
  }
});

// ---- 管理员：注册审核、邀请码与账号管理 ----

async function loadUsers() {
  try {
    const { users, invites = [], allPacks } = await api("/api/users");
    state.allPacksForAdmin = allPacks;

    const pending = users.filter((u) => u.status === "pending");
    const active = users.filter((u) => u.status !== "pending");

    // 侧边栏红点
    const navBadge = $("nav-pending-badge");
    navBadge.textContent = String(pending.length);
    navBadge.classList.toggle("hidden", pending.length === 0);

    // 待审核注册列表
    const pCard = $("pending-card");
    const pList = $("pending-list");
    pCard.classList.toggle("hidden", pending.length === 0);
    pList.innerHTML = "";
    for (const u of pending) {
      const item = document.createElement("div");
      item.className = "pending-item";
      const meta = document.createElement("div");
      meta.className = "pending-meta";
      meta.innerHTML = `<div><strong class="mono">${u.username}</strong> <span class="muted">(${u.displayName})</span></div>
        <div class="pending-note">${u.note || "无备注"} · ${u.createdAt ? new Date(u.createdAt).toLocaleString() : ""}</div>`;
      const btns = document.createElement("div");
      btns.className = "btn-row";

      const okAuto = document.createElement("button");
      okAuto.className = "btn btn-ok btn-xs";
      okAuto.textContent = `通过并建包 friends_${u.username}`;
      okAuto.onclick = async () => {
        try {
          await api("/api/users/approve", {
            method: "POST",
            body: JSON.stringify({ username: u.username, role: "creator", createPersonalPack: true }),
          });
          toast(`已批准 ${u.username} 并创建专属包 friends_${u.username}`);
          loadUsers();
          loadPacks();
        } catch (err) { toast(err.message); }
      };

      const reject = document.createElement("button");
      reject.className = "btn btn-danger btn-xs";
      reject.textContent = "拒绝";
      reject.onclick = async () => {
        if (!confirm(`确定拒绝并删除注册申请 ${u.username} 吗？`)) return;
        try {
          await api(`/api/users?username=${encodeURIComponent(u.username)}`, { method: "DELETE" });
          toast("已拒绝申请");
          loadUsers();
        } catch (err) { toast(err.message); }
      };

      btns.append(okAuto, reject);
      item.append(meta, btns);
      pList.appendChild(item);
    }

    // 邀请码表
    const invBody = $("invites-tbody");
    invBody.innerHTML = "";
    if (invites.length === 0) {
      invBody.innerHTML = `<tr><td colspan="5" class="muted">暂无邀请码，点击右上角「+ 生成邀请码」即可发给朋友自助注册</td></tr>`;
    } else {
      for (const inv of invites) {
        const tr = document.createElement("tr");
        const grantText = [
          inv.autoPersonalPack ? "自动建 friends_<用户名>" : "",
          ...(inv.packs || []),
        ].filter(Boolean).join(" + ") || "无";
        tr.innerHTML = `
          <td class="mono"><strong>${inv.code}</strong></td>
          <td class="mono">${grantText}</td>
          <td class="mono">${inv.used} / ${inv.maxUses === 0 ? "∞" : inv.maxUses}</td>
          <td class="muted">${inv.note || "-"}</td>
          <td style="text-align:right;"></td>
        `;
        const act = tr.lastElementChild;
        const copyBtn = document.createElement("button");
        copyBtn.className = "btn btn-ghost btn-xs";
        copyBtn.textContent = "复制";
        copyBtn.onclick = () => {
          navigator.clipboard?.writeText(inv.code);
          toast(`已复制邀请码 ${inv.code}`);
        };
        const delBtn = document.createElement("button");
        delBtn.className = "btn btn-danger btn-xs";
        delBtn.style.marginLeft = "6px";
        delBtn.textContent = "作废";
        delBtn.onclick = async () => {
          try {
            await api(`/api/invites?code=${encodeURIComponent(inv.code)}`, { method: "DELETE" });
            toast("邀请码已作废");
            loadUsers();
          } catch (err) { toast(err.message); }
        };
        act.append(copyBtn, delBtn);
        invBody.appendChild(tr);
      }
    }

    // 已激活账号表
    const tbody = $("users-tbody");
    tbody.innerHTML = "";
    for (const u of active) {
      const tr = document.createElement("tr");
      tr.innerHTML = `
        <td class="mono">${u.username}</td>
        <td>${u.displayName}</td>
        <td><span class="badge ${u.role === "admin" ? "badge-ok" : "badge-cyan"}">${u.role === "admin" ? "管理员" : "创作者"}</span></td>
        <td class="mono">${(u.packs || []).join(", ") || "-"}</td>
        <td style="text-align:right;"></td>
      `;
      const act = tr.lastElementChild;
      const editBtn = document.createElement("button");
      editBtn.className = "btn btn-ghost btn-xs";
      editBtn.textContent = "编辑";
      editBtn.onclick = () => openUserModal(u);
      act.appendChild(editBtn);

      if (u.username !== state.user.username) {
        const delBtn = document.createElement("button");
        delBtn.className = "btn btn-danger btn-xs";
        delBtn.style.marginLeft = "6px";
        delBtn.textContent = "删除";
        delBtn.onclick = async () => {
          if (!confirm(`确定删除账号 ${u.username} 吗？`)) return;
          try {
            await api(`/api/users?username=${encodeURIComponent(u.username)}`, { method: "DELETE" });
            toast("已删除账号");
            loadUsers();
          } catch (err) { toast(err.message); }
        };
        act.appendChild(delBtn);
      }
      tbody.appendChild(tr);
    }
  } catch (err) {
    toast(err.message);
  }
}

function renderPackCheckboxes(containerId, ownedSet) {
  const wrap = $(containerId);
  wrap.innerHTML = "";
  for (const p of state.allPacksForAdmin) {
    const lbl = document.createElement("label");
    lbl.className = "check-pill";
    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.value = p;
    cb.checked = ownedSet.has(p);
    lbl.append(cb, document.createTextNode(p));
    wrap.appendChild(lbl);
  }
}

function openUserModal(u = null) {
  $("u-username").value = u ? u.username : "";
  $("u-username").disabled = Boolean(u);
  $("u-display").value = u ? u.displayName : "";
  $("u-role").value = u ? u.role : "creator";
  $("u-password").value = "";
  renderPackCheckboxes("u-packs-checks", new Set(u?.packs || []));
  $("u-packs-wrap").classList.toggle("hidden", $("u-role").value === "admin");
  $("user-modal").classList.remove("hidden");
}

$("u-role").addEventListener("change", () => {
  $("u-packs-wrap").classList.toggle("hidden", $("u-role").value === "admin");
});
$("btn-new-user").addEventListener("click", () => openUserModal(null));
$("user-modal-close").addEventListener("click", () => $("user-modal").classList.add("hidden"));

$("user-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const packs = Array.from(document.querySelectorAll("#u-packs-checks input:checked")).map((c) => c.value);
  try {
    await api("/api/users", {
      method: "POST",
      body: JSON.stringify({
        username: $("u-username").value,
        displayName: $("u-display").value,
        role: $("u-role").value,
        password: $("u-password").value,
        packs,
      }),
    });
    $("user-modal").classList.add("hidden");
    toast("账号已保存");
    loadUsers();
  } catch (err) { toast(err.message); }
});

// ---- 邀请码弹窗 ----

$("btn-new-invite").addEventListener("click", () => {
  $("invite-form").reset();
  $("inv-auto-pack").checked = true;
  renderPackCheckboxes("inv-packs-checks", new Set());
  $("invite-modal").classList.remove("hidden");
});
$("invite-modal-close").addEventListener("click", () => $("invite-modal").classList.add("hidden"));

$("invite-form").addEventListener("submit", async (e) => {
  e.preventDefault();
  const packs = Array.from(document.querySelectorAll("#inv-packs-checks input:checked")).map((c) => c.value);
  try {
    const { invite } = await api("/api/invites", {
      method: "POST",
      body: JSON.stringify({
        autoPersonalPack: $("inv-auto-pack").checked,
        maxUses: Number($("inv-max").value || 0),
        note: $("inv-note").value,
        packs,
      }),
    });
    $("invite-modal").classList.add("hidden");
    navigator.clipboard?.writeText(invite.code);
    toast(`已生成并复制邀请码：${invite.code}`);
    loadUsers();
  } catch (err) { toast(err.message); }
});

// ---- 管理员：部署、配置与审计日志 ----

let latestSyncCfg = {};

async function loadOpsOverview() {
  try {
    const data = await api("/api/ops/overview");
    const rconPill = $("ops-rcon-pill");
    rconPill.textContent = data.rconConfigured ? `已配置 (端口 ${data.rconPort})` : "未配置";
    rconPill.className = `badge ${data.rconConfigured ? "badge-ok" : "badge-amber"}`;

    const modsEl = $("ops-mods-list");
    modsEl.innerHTML = "";
    if (!data.mods?.length) {
      modsEl.innerHTML = `<div class="muted">mods 目录为空</div>`;
    } else {
      for (const m of data.mods) {
        const row = document.createElement("div");
        row.className = "mod-row";
        row.innerHTML = `<span class="mono">${m.name}</span><span class="muted mono">${fmtBytes(m.size)}</span>`;
        modsEl.appendChild(row);
      }
    }

    latestSyncCfg = data.syncConfig || {};
    const grid = $("ops-sync-grid");
    grid.innerHTML = "";
    const fields = [
      ["maxTreeMb", "总镜像上限 (MB)", 1024],
      ["maxFileMb", "单文件上限 (MB)", 16],
      ["maxUploadMb", "单次推送上限 (MB)", 64],
      ["maxUploadFiles", "单次推送文件数", 256],
      ["maxFiles", "总文件数上限", 8192],
      ["transferTimeoutSeconds", "传输超时 (秒)", 60],
      ["historyKeep", "保留历史版本数", 16],
    ];
    for (const [key, label, def] of fields) {
      const wrap = document.createElement("label");
      wrap.className = "field";
      wrap.style.marginBottom = "0";
      wrap.innerHTML = `<span>${label}</span><input type="number" data-sync-key="${key}" value="${latestSyncCfg[key] ?? def}" />`;
      grid.appendChild(wrap);
    }

    const tbody = $("ops-audit-tbody");
    tbody.innerHTML = "";
    if (!data.audit?.length) {
      tbody.innerHTML = `<tr><td colspan="5" class="muted">暂无操作记录</td></tr>`;
    } else {
      for (const a of data.audit) {
        const tr = document.createElement("tr");
        tr.innerHTML = `
          <td class="muted">${a.ts ? new Date(a.ts).toLocaleString() : "-"}</td>
          <td class="mono">${a.actor || "-"}</td>
          <td><span class="badge badge-cyan">${a.action || "-"}</span></td>
          <td class="mono">${a.target || "-"}</td>
          <td class="muted">${a.detail || "-"}</td>
        `;
        tbody.appendChild(tr);
      }
    }
  } catch (err) {
    toast(err.message);
  }
}

$("ops-rcon-form")?.addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const r = await api("/api/ops/rcon", { method: "POST", body: JSON.stringify({ password: $("ops-rcon-pw").value }) });
    $("ops-rcon-pw").value = "";
    toast(`RCON 已配置（端口 ${r.port}），重启一次 MC 服务器后生效`, 5000);
    loadOpsOverview();
    refreshStatus();
  } catch (err) { toast(err.message); }
});

$("btn-save-sync-cfg")?.addEventListener("click", async () => {
  const next = { ...latestSyncCfg };
  document.querySelectorAll("[data-sync-key]").forEach((inp) => {
    next[inp.dataset.syncKey] = Number(inp.value);
  });
  try {
    await api("/api/ops/sync-config", { method: "PUT", body: JSON.stringify({ config: next }) });
    toast("同步配置已保存");
    loadOpsOverview();
  } catch (err) { toast(err.message); }
});

$("jar-input")?.addEventListener("change", async (e) => {
  const file = e.target.files?.[0];
  e.target.value = "";
  if (!file) return;
  try {
    const res = await new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open("POST", `/api/ops/deploy-jar?filename=${encodeURIComponent(file.name)}`);
      xhr.withCredentials = true;
      xhr.onload = () => {
        try {
          const d = JSON.parse(xhr.responseText);
          if (xhr.status >= 200 && xhr.status < 300 && d.ok) resolve(d);
          else reject(new Error(d.error || `HTTP ${xhr.status}`));
        } catch { reject(new Error(`HTTP ${xhr.status}`)); }
      };
      xhr.onerror = () => reject(new Error("网络中断"));
      xhr.send(file);
    });
    toast(res.status === "deployed"
      ? `已部署 ${file.name}（旧包已备份），重启服务器生效`
      : `服务器运行中文件被占用，已暂存到 mods_pending/${file.name}`, 6000);
    loadOpsOverview();
  } catch (err) { toast(`Jar 部署失败: ${err.message}`, 5000); }
});

$("btn-refresh-ops")?.addEventListener("click", loadOpsOverview);

bootstrap();
