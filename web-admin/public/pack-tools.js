function escapeHtml(value) {
  return String(value ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

function formatBytes(bytes) {
  const n = Number(bytes) || 0;
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  if (n < 1024 * 1024 * 1024) return `${(n / 1048576).toFixed(2)} MB`;
  return `${(n / 1073741824).toFixed(2)} GB`;
}

function formatLag(deltaMs) {
  const sec = Math.max(0, Math.round(deltaMs / 1000));
  if (sec < 60) return `${sec} 秒`;
  const min = Math.round(sec / 60);
  if (min < 60) return `${min} 分钟`;
  const hrs = (min / 60).toFixed(1);
  if (Number(hrs) < 24) return `${hrs} 小时`;
  return `${(min / 1440).toFixed(1)} 天`;
}

function readAllDirectoryEntries(reader) {
  return new Promise((resolve, reject) => {
    const all = [];
    const readBatch = () => {
      reader.readEntries(
        (batch) => {
          if (!batch || batch.length === 0) {
            resolve(all);
          } else {
            all.push(...batch);
            readBatch();
          }
        },
        (err) => reject(err)
      );
    };
    readBatch();
  });
}

function readEntryFile(fileEntry) {
  return new Promise((resolve, reject) => {
    fileEntry.file(resolve, reject);
  });
}

async function traverseEntry(entry, prefix, out) {
  if (!entry) return;
  const relPath = prefix ? `${prefix}/${entry.name}` : entry.name;
  if (entry.isFile) {
    const file = await readEntryFile(entry);
    out.push({ file, relPath });
  } else if (entry.isDirectory) {
    const reader = entry.createReader();
    const children = await readAllDirectoryEntries(reader);
    for (const child of children) {
      await traverseEntry(child, relPath, out);
    }
  }
}

export async function collectDroppedEntries(dataTransfer) {
  if (!dataTransfer) return [];

  const items = dataTransfer.items ? Array.from(dataTransfer.items) : [];
  const fallbackFiles = dataTransfer.files ? Array.from(dataTransfer.files) : [];

  const hasWebkitEntry = items.some((item) => typeof item.webkitGetAsEntry === "function");
  if (hasWebkitEntry) {
    // 同步快照所有 entry，避免 await 之后 DataTransferItemList 被浏览器清空
    const entries = items
      .filter((item) => item.kind === "file")
      .map((item) => item.webkitGetAsEntry())
      .filter(Boolean);

    if (entries.length > 0) {
      const results = [];
      for (const entry of entries) {
        await traverseEntry(entry, "", results);
      }
      return results;
    }
  }

  return fallbackFiles.map((file) => ({
    file,
    relPath: String(file.webkitRelativePath || file.name || "")
      .replace(/\\/g, "/")
      .replace(/^\/+/, ""),
  }));
}

function renderSection({ title, count, accent, badgeBg, itemsHtml }) {
  return `
    <div style="background:var(--surface-2,rgba(22,31,50,0.72));border:1px solid var(--border,rgba(255,255,255,0.08));border-left:3px solid ${accent};border-radius:12px;padding:12px 14px;display:flex;flex-direction:column;gap:8px;">
      <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;">
        <span style="font-weight:600;color:var(--text,#f1f5ff);font-size:13px;">${escapeHtml(title)}</span>
        <span style="font-size:12px;font-weight:600;padding:2px 8px;border-radius:999px;background:${badgeBg};color:${accent};">${count} 项</span>
      </div>
      <ul style="list-style:none;margin:0;padding:0;display:flex;flex-direction:column;gap:6px;">
        ${itemsHtml}
      </ul>
    </div>
  `;
}

export function renderAuditHtml(audit) {
  const data = audit || {};
  const oversizedGlb = Array.isArray(data.oversizedGlb) ? data.oversizedGlb : [];
  const invalidPng = Array.isArray(data.invalidPng) ? data.invalidPng : [];
  const staleLods = Array.isArray(data.staleLods) ? data.staleLods : [];
  const unreferencedGlbs = Array.isArray(data.unreferencedGlbs) ? data.unreferencedGlbs : [];
  const summary = data.summary || {
    totalFiles: 0,
    totalBytes: 0,
    issueCount:
      oversizedGlb.length +
      invalidPng.length +
      staleLods.length +
      unreferencedGlbs.length,
  };

  const issueCount = Number(summary.issueCount) || 0;
  const statusColor = issueCount === 0 ? "var(--ok,#22c55e)" : "var(--warn,#f59e0b)";

  const summaryBar = `
    <div style="display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:10px;">
      <div style="background:var(--surface,rgba(13,18,31,0.88));border:1px solid var(--border,rgba(255,255,255,0.08));border-radius:10px;padding:10px 12px;">
        <div style="font-size:11px;color:var(--muted,#8b9bb9);">总文件数</div>
        <div style="font-size:18px;font-weight:700;color:var(--text,#f1f5ff);margin-top:2px;">${Number(summary.totalFiles) || 0}</div>
      </div>
      <div style="background:var(--surface,rgba(13,18,31,0.88));border:1px solid var(--border,rgba(255,255,255,0.08));border-radius:10px;padding:10px 12px;">
        <div style="font-size:11px;color:var(--muted,#8b9bb9);">总占用体积</div>
        <div style="font-size:18px;font-weight:700;color:var(--text,#f1f5ff);margin-top:2px;">${escapeHtml(formatBytes(summary.totalBytes))}</div>
      </div>
      <div style="background:var(--surface,rgba(13,18,31,0.88));border:1px solid var(--border,rgba(255,255,255,0.08));border-radius:10px;padding:10px 12px;">
        <div style="font-size:11px;color:var(--muted,#8b9bb9);">待处理问题</div>
        <div style="font-size:18px;font-weight:700;color:${statusColor};margin-top:2px;">${issueCount}</div>
      </div>
    </div>
  `;

  if (issueCount === 0) {
    return `
      <div style="display:flex;flex-direction:column;gap:12px;">
        ${summaryBar}
        <div style="background:rgba(34,197,94,0.1);border:1px solid rgba(34,197,94,0.32);border-radius:12px;padding:16px;display:flex;align-items:center;gap:12px;">
          <div style="width:32px;height:32px;border-radius:999px;background:rgba(34,197,94,0.2);color:var(--ok,#22c55e);display:flex;align-items:center;justify-content:center;font-weight:700;font-size:16px;flex-shrink:0;">✓</div>
          <div>
            <div style="font-weight:700;color:var(--ok,#22c55e);font-size:14px;">全部通过</div>
            <div style="font-size:12px;color:var(--muted,#8b9bb9);margin-top:2px;">未发现超限 GLB、异常 PNG、过期 LOD 或未引用模型。</div>
          </div>
        </div>
      </div>
    `;
  }

  const sections = [];

  if (oversizedGlb.length > 0) {
    const itemsHtml = oversizedGlb
      .map(
        (item) => `
          <li style="display:flex;justify-content:space-between;align-items:center;gap:10px;padding:6px 8px;border-radius:8px;background:rgba(255,255,255,0.03);font-size:12px;">
            <code style="word-break:break-all;">${escapeHtml(item.path)}</code>
            <span style="color:var(--danger,#f43f5e);font-weight:600;white-space:nowrap;">${escapeHtml(item.sizeMb)} MB</span>
          </li>
        `
      )
      .join("");
    sections.push(
      renderSection({
        title: "超限 GLB 模型（超过 16 MB 上限）",
        count: oversizedGlb.length,
        accent: "var(--danger,#f43f5e)",
        badgeBg: "rgba(244,63,94,0.16)",
        itemsHtml,
      })
    );
  }

  if (invalidPng.length > 0) {
    const itemsHtml = invalidPng
      .map(
        (item) => `
          <li style="display:flex;flex-direction:column;gap:3px;padding:6px 8px;border-radius:8px;background:rgba(255,255,255,0.03);font-size:12px;">
            <code style="word-break:break-all;">${escapeHtml(item.path)}</code>
            <span style="color:var(--danger,#f43f5e);">${escapeHtml(item.reason)}</span>
          </li>
        `
      )
      .join("");
    sections.push(
      renderSection({
        title: "异常 PNG 贴图",
        count: invalidPng.length,
        accent: "var(--danger,#f43f5e)",
        badgeBg: "rgba(244,63,94,0.16)",
        itemsHtml,
      })
    );
  }

  if (staleLods.length > 0) {
    const itemsHtml = staleLods
      .map((item) => {
        const lag = formatLag((Number(item.baseMtimeMs) || 0) - (Number(item.lodMtimeMs) || 0));
        return `
          <li style="display:flex;flex-direction:column;gap:3px;padding:6px 8px;border-radius:8px;background:rgba(255,255,255,0.03);font-size:12px;">
            <div style="display:flex;flex-wrap:wrap;align-items:center;gap:6px;">
              <code style="word-break:break-all;">${escapeHtml(item.lodPath)}</code>
              <span style="color:var(--muted,#8b9bb9);">落后于</span>
              <code style="word-break:break-all;">${escapeHtml(item.basePath)}</code>
            </div>
            <span style="color:var(--warn,#f59e0b);">基础模型更新于 LOD 之后约 ${escapeHtml(lag)}</span>
          </li>
        `;
      })
      .join("");
    sections.push(
      renderSection({
        title: "过期 LOD 模型",
        count: staleLods.length,
        accent: "var(--warn,#f59e0b)",
        badgeBg: "rgba(245,158,11,0.16)",
        itemsHtml,
      })
    );
  }

  if (unreferencedGlbs.length > 0) {
    const itemsHtml = unreferencedGlbs
      .map(
        (relPath) => `
          <li style="padding:6px 8px;border-radius:8px;background:rgba(255,255,255,0.03);font-size:12px;">
            <code style="word-break:break-all;">${escapeHtml(relPath)}</code>
          </li>
        `
      )
      .join("");
    sections.push(
      renderSection({
        title: "未引用的 GLB 模型（assets/models/ 下）",
        count: unreferencedGlbs.length,
        accent: "var(--primary-2,#38bdf8)",
        badgeBg: "rgba(56,189,248,0.16)",
        itemsHtml,
      })
    );
  }

  return `
    <div style="display:flex;flex-direction:column;gap:12px;">
      ${summaryBar}
      ${sections.join("")}
    </div>
  `;
}
