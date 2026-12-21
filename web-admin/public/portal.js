import { disposeGlbViewer, openGlbViewer } from "/glb-viewer.js";

const $ = (id) => document.getElementById(id);

const portalState = {
  page: "home",
  portal: null,
  server: null,
  packs: [],
  activeTag: "全部",
  searchQuery: "",
  activeGuideId: null,
  user: null,
  cdks: [],
};

function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function fmtSize(n) {
  if (!n) return "0 B";
  const u = ["B", "KB", "MB", "GB"];
  let v = n;
  let i = 0;
  while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
  return `${v.toFixed(i === 0 ? 0 : 1)} ${u[i]}`;
}

function portalToast(msg, ms = 2600) {
  const el = $("ap-toast");
  if (!el) return;
  el.textContent = msg;
  el.classList.remove("hidden");
  clearTimeout(portalToast._t);
  portalToast._t = setTimeout(() => el.classList.add("hidden"), ms);
}

async function pubApi(url, opts = {}) {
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

async function copyText(text, okMsg = "已复制到剪贴板") {
  try {
    await navigator.clipboard.writeText(text);
    portalToast(okMsg);
  } catch {
    const ta = document.createElement("textarea");
    ta.value = text;
    document.body.appendChild(ta);
    ta.select();
    document.execCommand("copy");
    ta.remove();
    portalToast(okMsg);
  }
}

export function setPortalUser(user) {
  portalState.user = user || null;
  renderNavAuth();
}

function renderNavAuth() {
  const u = portalState.user;
  const guestBox = $("ap-auth-guest");
  const userBox = $("ap-auth-user");
  const adminBtn = $("ap-btn-portal-settings");
  if (!guestBox || !userBox) return;
  if (u) {
    guestBox.classList.add("hidden");
    userBox.classList.remove("hidden");
    $("ap-user-label").textContent = u.displayName || u.username;
    if (adminBtn) adminBtn.classList.toggle("hidden", u.role !== "admin");
  } else {
    guestBox.classList.remove("hidden");
    userBox.classList.add("hidden");
    if (adminBtn) adminBtn.classList.add("hidden");
  }
}

export function switchPortalPage(page) {
  portalState.page = page;
  document.querySelectorAll("#portal-view .ap-link[data-page]").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.page === page);
  });
  ["home", "workshop", "guides", "support"].forEach((p) => {
    const sec = $(`ap-page-${p}`);
    if (sec) sec.classList.toggle("hidden", p !== page);
  });
  window.scrollTo({ top: 0, behavior: "smooth" });
}

export async function refreshPortalData() {
  try {
    const [portalRes, wsRes] = await Promise.all([
      pubApi("/api/public/portal"),
      pubApi("/api/public/workshop"),
    ]);
    portalState.portal = portalRes.portal;
    portalState.server = portalRes.server;
    portalState.packs = wsRes.packs || [];
    renderHome();
    renderWorkshop();
    renderGuides();
    renderSupport();
  } catch (err) {
    portalToast(`加载官网数据失败：${err.message}`);
  }
}

function renderHome() {
  const p = portalState.portal;
  const s = portalState.server || {};
  if (!p) return;

  $("ap-brand-name").textContent = p.siteName || "领主纪元";
  $("ap-hero-title").textContent = p.siteName || "领主纪元 · LordEra";
  $("ap-hero-sub").textContent = p.tagline || "";
  $("ap-server-ip").textContent = p.serverAddress || "127.0.0.1:25565";
  $("ap-mc-ver").textContent = p.mcVersion || "Minecraft 1.21.1 · NeoForge";

  const dot = $("ap-status-dot");
  const txt = $("ap-status-text");
  dot.classList.toggle("online", Boolean(s.online));
  txt.textContent = s.online ? "服务器运行中 · 欢迎加入" : "服务器维护中 / 离线";

  const dlBtn = $("ap-btn-download-pack");
  if (p.modpackUrl) {
    dlBtn.href = p.modpackUrl;
    dlBtn.classList.remove("hidden");
  } else {
    dlBtn.classList.add("hidden");
  }

  const ghUrl = p.githubUrl || "";
  const ghHero = $("ap-btn-github-hero");
  const ghFoot = $("ap-link-github-footer");
  if (ghHero) {
    if (ghUrl) { ghHero.href = ghUrl; ghHero.classList.remove("hidden"); }
    else { ghHero.classList.add("hidden"); }
  }
  if (ghFoot) {
    if (ghUrl) { ghFoot.href = ghUrl; ghFoot.classList.remove("hidden"); }
    else { ghFoot.classList.add("hidden"); }
  }

  $("ap-m-packs").textContent = String(s.packCount ?? portalState.packs.length);
  $("ap-m-models").textContent = String(s.modelCount ?? 0);
  $("ap-m-scripts").textContent = String(s.scriptCount ?? 0);
  $("ap-m-ver").textContent = "1.21.1";

  // Announcements
  const annEl = $("ap-announcements");
  const anns = p.announcements || [];
  annEl.innerHTML = anns.length
    ? anns.map((a) => `
      <article class="ap-card">
        <div class="ap-ann-meta">
          <span class="ap-tag">${esc(a.tag || "公告")}</span>
          <span>${esc(a.date || "")}</span>
        </div>
        <h3>${esc(a.title)}</h3>
        <p>${esc(a.summary)}</p>
      </article>
    `).join("")
    : `<div class="ap-card-soft"><p>暂无最新公告。</p></div>`;

  // Featured workshop preview (top 3 packs)
  const featEl = $("ap-featured-packs");
  const featured = portalState.packs.slice(0, 3);
  featEl.innerHTML = featured.length
    ? featured.map((pk) => renderPackCardHtml(pk)).join("")
    : `<div class="ap-card-soft" style="grid-column:1/-1;"><p>服务器暂未上架创意工坊扩展包。</p></div>`;
  bindPackCardButtons(featEl);
}

function renderPackCardHtml(pk) {
  const iconsHtml = (pk.icons || []).slice(0, 4).map((ic) =>
    `<img class="ap-ws-icon" src="${esc(ic.url)}" alt="${esc(ic.name)}" loading="lazy" />`
  ).join("");
  const tagsHtml = (pk.tags || []).slice(0, 3).map((t) => `<span class="ap-tag gray">${esc(t)}</span>`).join("");
  const has3d = pk.models && pk.models.length > 0;
  return `
    <article class="ap-card interactive ap-ws-card">
      <div class="ap-ws-cover">
        ${has3d ? `<span class="ap-ws-3d-badge">3D · ${pk.models.length} 模型</span>` : ""}
        <div class="ap-ws-icons">${iconsHtml || `<div class="ap-ws-icon" style="display:grid;place-items:center;font-weight:700;color:#6e6e73;">${esc(pk.id.slice(0, 2).toUpperCase())}</div>`}</div>
        <div style="display:flex;gap:6px;flex-wrap:wrap;">${tagsHtml}</div>
      </div>
      <div class="ap-ws-body">
        <div class="ap-ws-title-row">
          <h3 class="ap-ws-title">${esc(pk.name)}</h3>
          <span class="ap-ws-ver">v${esc(pk.version)}</span>
        </div>
        <p>${esc(pk.description)}</p>
        <div class="ap-ws-meta">
          <span>作者：${esc(pk.authors)}</span>
          <span>脚本：${pk.stats.scripts}</span>
          <span>体积：${fmtSize(pk.stats.totalSize)}</span>
        </div>
        <div class="ap-ws-actions">
          ${has3d ? `<button type="button" class="ap-btn ap-btn-primary ap-btn-sm" data-open-pack="${esc(pk.id)}" data-open-3d="1">3D 预览</button>` : ""}
          <button type="button" class="ap-btn ap-btn-secondary ap-btn-sm" data-open-pack="${esc(pk.id)}">查看详情</button>
        </div>
      </div>
    </article>
  `;
}

function bindPackCardButtons(root) {
  root.querySelectorAll("[data-open-pack]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const pk = portalState.packs.find((p) => p.id === btn.dataset.openPack);
      if (pk) openWorkshopDetail(pk, btn.dataset.open3d === "1");
    });
  });
}

function renderWorkshop() {
  const allTags = new Set(["全部"]);
  portalState.packs.forEach((pk) => (pk.tags || []).forEach((t) => allTags.add(t)));

  const chipsEl = $("ap-ws-chips");
  chipsEl.innerHTML = [...allTags].map((t) => `
    <button type="button" class="ap-chip ${portalState.activeTag === t ? "active" : ""}" data-tag="${esc(t)}">${esc(t)}</button>
  `).join("");
  chipsEl.querySelectorAll(".ap-chip").forEach((btn) => {
    btn.addEventListener("click", () => {
      portalState.activeTag = btn.dataset.tag;
      renderWorkshop();
    });
  });

  const q = portalState.searchQuery.trim().toLowerCase();
  const filtered = portalState.packs.filter((pk) => {
    const tagOk = portalState.activeTag === "全部" || (pk.tags || []).includes(portalState.activeTag);
    if (!tagOk) return false;
    if (!q) return true;
    const hay = `${pk.id} ${pk.name} ${pk.description} ${pk.authors} ${(pk.tags || []).join(" ")} ${(pk.models || []).map((m) => m.name).join(" ")}`.toLowerCase();
    return hay.includes(q);
  });

  const grid = $("ap-ws-grid");
  grid.innerHTML = filtered.length
    ? filtered.map((pk) => renderPackCardHtml(pk)).join("")
    : `<div class="ap-card-soft" style="grid-column:1/-1;text-align:center;padding:42px;"><p>没有找到匹配的创意工坊作品。</p></div>`;
  bindPackCardButtons(grid);
}

function openWorkshopDetail(pk, focus3d = false) {
  const modal = $("ap-ws-modal");
  $("ap-ws-modal-title").textContent = `${pk.name} · v${pk.version}`;
  $("ap-ws-modal-meta").textContent = `包 ID: ${pk.id} · 作者: ${pk.authors} · ${pk.stats.models} 个 3D 模型 · ${pk.stats.scripts} 个脚本 · 总大小 ${fmtSize(pk.stats.totalSize)}`;
  $("ap-ws-modal-desc").textContent = pk.description;

  const pills = $("ap-ws-modal-models");
  const stageWrap = $("ap-ws-modal-stage-wrap");
  const stage = $("ap-ws-modal-stage");
  disposeGlbViewer();
  stage.innerHTML = "";

  if (pk.models && pk.models.length > 0) {
    stageWrap.classList.remove("hidden");
    const loadModel = (idx) => {
      const m = pk.models[idx];
      if (!m) return;
      pills.querySelectorAll(".ap-chip").forEach((b, i) => b.classList.toggle("active", i === idx));
      openGlbViewer(stage, m.url, m.fileName);
    };
    pills.innerHTML = pk.models.map((m, i) => `
      <button type="button" class="ap-chip ${i === 0 ? "active" : ""}" data-midx="${i}">${esc(m.name)} (${fmtSize(m.size)})</button>
    `).join("");
    pills.querySelectorAll(".ap-chip").forEach((btn) => {
      btn.addEventListener("click", () => loadModel(Number(btn.dataset.midx)));
    });
    modal.classList.remove("hidden");
    loadModel(0);
    if (focus3d) stageWrap.scrollIntoView({ behavior: "smooth", block: "nearest" });
  } else {
    stageWrap.classList.add("hidden");
    pills.innerHTML = "";
    modal.classList.remove("hidden");
  }
}

function renderGuides() {
  const guides = portalState.portal?.guides || [];
  if (!guides.length) return;
  if (!portalState.activeGuideId || !guides.some((g) => g.id === portalState.activeGuideId)) {
    portalState.activeGuideId = guides[0].id;
  }

  const playerGuides = guides.filter((g) => g.category === "player");
  const creatorGuides = guides.filter((g) => g.category !== "player");

  const navEl = $("ap-guide-nav");
  navEl.innerHTML = `
    <div class="ap-guide-group">玩家指南</div>
    ${playerGuides.map((g) => `<button type="button" class="ap-guide-nav-btn ${g.id === portalState.activeGuideId ? "active" : ""}" data-gid="${esc(g.id)}">${esc(g.title)}</button>`).join("")}
    <div class="ap-guide-group">创作者教程</div>
    ${creatorGuides.map((g) => `<button type="button" class="ap-guide-nav-btn ${g.id === portalState.activeGuideId ? "active" : ""}" data-gid="${esc(g.id)}">${esc(g.title)}</button>`).join("")}
  `;
  navEl.querySelectorAll(".ap-guide-nav-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      portalState.activeGuideId = btn.dataset.gid;
      renderGuides();
    });
  });

  const cur = guides.find((g) => g.id === portalState.activeGuideId) || guides[0];
  const art = $("ap-guide-article");
  art.innerHTML = `
    <div class="ap-ann-meta" style="margin-bottom:12px;">
      <span class="ap-tag">${esc(cur.badge || "教程")}</span>
      <span>预计阅读 ${esc(cur.readTime || "3 分钟")}</span>
    </div>
    <h2 class="ap-h2" style="font-size:30px;">${esc(cur.title)}</h2>
    <p class="ap-lead" style="margin-bottom:24px;">${esc(cur.summary)}</p>
    ${(cur.steps || []).map((st, idx) => `
      <div class="ap-guide-step">
        <h4>${esc(st.heading)}</h4>
        <p>${esc(st.body)}</p>
        ${st.code ? `<div class="ap-code-box"><button type="button" class="ap-code-copy" data-copy-idx="${idx}">复制</button>${esc(st.code)}</div>` : ""}
      </div>
    `).join("")}
  `;
  art.querySelectorAll(".ap-code-copy").forEach((btn) => {
    btn.addEventListener("click", () => {
      const st = cur.steps[Number(btn.dataset.copyIdx)];
      if (st?.code) copyText(st.code, "指令已复制");
    });
  });
}

function renderSupport() {
  const p = portalState.portal;
  if (!p) return;
  const tiers = p.supportTiers || [];
  const afdian = p.afdianUrl || "https://afdian.com/";
  $("ap-support-tiers").innerHTML = tiers.map((t, idx) => `
    <div class="ap-card ap-tier-card ${idx === 1 ? "featured" : ""}">
      <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
        <h3 style="margin:0;">${esc(t.name)}</h3>
        <span class="ap-tag ${idx === 1 ? "" : "gray"}">${esc(t.badge || "赞助")}</span>
      </div>
      <div class="ap-tier-price">${esc(t.price)}<span>${esc(t.period || "")}</span></div>
      <ul class="ap-perk-list">
        ${(t.perks || []).map((pk) => `<li>${esc(pk)}</li>`).join("")}
      </ul>
      <a class="ap-btn ${idx === 1 ? "ap-btn-primary" : "ap-btn-secondary"}" href="${esc(afdian)}" target="_blank" rel="noopener" style="margin-top:auto;">前往赞助获取兑换码</a>
    </div>
  `).join("");
}

// ---- Admin Portal Config & CDK Modal ----
async function openAdminPortalModal() {
  const p = portalState.portal || {};
  $("ap-cfg-sitename").value = p.siteName || "";
  $("ap-cfg-tagline").value = p.tagline || "";
  $("ap-cfg-ip").value = p.serverAddress || "";
  $("ap-cfg-mcver").value = p.mcVersion || "";
  $("ap-cfg-modpack").value = p.modpackUrl || "";
  $("ap-cfg-github").value = p.githubUrl || "";
  $("ap-cfg-afdian").value = p.afdianUrl || "";
  $("ap-admin-modal").classList.remove("hidden");
  await refreshAdminCdks();
}

async function refreshAdminCdks() {
  try {
    const { codes } = await pubApi("/api/admin/cdk");
    portalState.cdks = codes || [];
    const tbody = $("ap-cdk-tbody");
    tbody.innerHTML = portalState.cdks.length
      ? portalState.cdks.map((c) => `
        <tr>
          <td style="font-family:ui-monospace,monospace;font-weight:600;">${esc(c.code)}</td>
          <td>${esc(c.rewardName)}</td>
          <td><span class="ap-tag ${c.status === "unused" ? "green" : "gray"}">${c.status === "unused" ? "未使用" : `已兑换 (${esc(c.redeemedBy || "-")})`}</span></td>
          <td style="display:flex;gap:6px;">
            <button type="button" class="ap-btn ap-btn-secondary ap-btn-sm" data-copy-cdk="${esc(c.code)}">复制</button>
            <button type="button" class="ap-btn ap-btn-ghost ap-btn-sm" data-del-cdk="${esc(c.code)}">删除</button>
          </td>
        </tr>
      `).join("")
      : `<tr><td colspan="4" style="color:#86868b;text-align:center;padding:18px;">暂无兑换码，可在上方一键批量生成。</td></tr>`;

    tbody.querySelectorAll("[data-copy-cdk]").forEach((btn) => {
      btn.addEventListener("click", () => copyText(btn.dataset.copyCdk, "兑换码已复制"));
    });
    tbody.querySelectorAll("[data-del-cdk]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        try {
          await pubApi(`/api/admin/cdk?code=${encodeURIComponent(btn.dataset.delCdk)}`, { method: "DELETE" });
          portalToast("已删除兑换码");
          refreshAdminCdks();
        } catch (err) {
          portalToast(err.message);
        }
      });
    });
  } catch (err) {
    portalToast(err.message);
  }
}

export function initPortal({ onRequestLogin, onEnterStudio }) {
  // Nav links
  document.querySelectorAll("#portal-view [data-page]").forEach((btn) => {
    btn.addEventListener("click", () => switchPortalPage(btn.dataset.page));
  });

  $("ap-btn-copy-ip")?.addEventListener("click", () => {
    copyText(portalState.portal?.serverAddress || "127.0.0.1:25565", "服务器地址已复制，打开游戏即可粘贴加入");
  });

  $("ap-btn-login")?.addEventListener("click", () => onRequestLogin("login"));
  $("ap-btn-register")?.addEventListener("click", () => onRequestLogin("register"));
  $("ap-btn-enter-studio")?.addEventListener("click", () => onEnterStudio());
  $("ap-btn-portal-settings")?.addEventListener("click", () => openAdminPortalModal());

  $("ap-ws-search")?.addEventListener("input", (e) => {
    portalState.searchQuery = e.target.value;
    renderWorkshop();
  });

  $("ap-ws-modal-close")?.addEventListener("click", () => {
    $("ap-ws-modal").classList.add("hidden");
    disposeGlbViewer();
  });

  $("ap-admin-modal-close")?.addEventListener("click", () => {
    $("ap-admin-modal").classList.add("hidden");
  });

  // Public CDK redeem
  $("ap-redeem-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    const msgEl = $("ap-redeem-msg");
    msgEl.className = "ap-alert hidden";
    try {
      const { result } = await pubApi("/api/public/redeem", {
        method: "POST",
        body: JSON.stringify({
          playerName: $("ap-redeem-player").value,
          code: $("ap-redeem-code").value,
        }),
      });
      msgEl.textContent = `兑换成功：【${result.rewardName}】—— ${result.message}`;
      msgEl.className = "ap-alert ok";
      $("ap-redeem-code").value = "";
    } catch (err) {
      msgEl.textContent = err.message;
      msgEl.className = "ap-alert err";
    }
  });

  // Admin portal config save
  $("ap-cfg-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      await pubApi("/api/admin/portal", {
        method: "PUT",
        body: JSON.stringify({
          siteName: $("ap-cfg-sitename").value,
          tagline: $("ap-cfg-tagline").value,
          serverAddress: $("ap-cfg-ip").value,
          mcVersion: $("ap-cfg-mcver").value,
          modpackUrl: $("ap-cfg-modpack").value,
          githubUrl: $("ap-cfg-github").value,
          afdianUrl: $("ap-cfg-afdian").value,
        }),
      });
      portalToast("官网信息已保存并实时生效");
      await refreshPortalData();
    } catch (err) {
      portalToast(err.message);
    }
  });

  // Admin CDK batch generator
  $("ap-cdk-form")?.addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const res = await pubApi("/api/admin/cdk", {
        method: "POST",
        body: JSON.stringify({
          rewardName: $("ap-cdk-reward").value,
          commandTemplate: $("ap-cdk-cmd").value,
          count: Number($("ap-cdk-count").value || 1),
        }),
      });
      $("ap-cdk-reward").value = "";
      $("ap-cdk-cmd").value = "";
      portalToast(`已生成 ${res.created.length} 个兑换码`);
      await refreshAdminCdks();
    } catch (err) {
      portalToast(err.message);
    }
  });

  // Escape closes Apple modals
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      if (!$("ap-ws-modal")?.classList.contains("hidden")) {
        $("ap-ws-modal").classList.add("hidden");
        disposeGlbViewer();
      }
      $("ap-admin-modal")?.classList.add("hidden");
    }
  });

  refreshPortalData();
}
