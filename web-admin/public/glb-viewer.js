// Zero-build Browser ESM GLB v2 metadata parser + Three.js 3D viewport viewer

const GLB_MAGIC = 0x46546c67; // "glTF"
const CHUNK_JSON = 0x4e4f534a; // "JSON"
const CHUNK_BIN = 0x004e4942; // "BIN\0"

const THREE_CDN_PROVIDERS = [
  {
    name: 'jsdelivr',
    three: 'https://cdn.jsdelivr.net/npm/three@0.170.0/+esm',
    controls: 'https://cdn.jsdelivr.net/npm/three@0.170.0/examples/jsm/controls/OrbitControls.js/+esm',
    loader: 'https://cdn.jsdelivr.net/npm/three@0.170.0/examples/jsm/loaders/GLTFLoader.js/+esm',
  },
  {
    name: 'unpkg',
    three: 'https://unpkg.com/three@0.170.0/build/three.module.js?module',
    controls: 'https://unpkg.com/three@0.170.0/examples/jsm/controls/OrbitControls.js?module',
    loader: 'https://unpkg.com/three@0.170.0/examples/jsm/loaders/GLTFLoader.js?module',
  },
  {
    name: 'esm.sh',
    three: 'https://esm.sh/three@0.170.0',
    controls: 'https://esm.sh/three@0.170.0/examples/jsm/controls/OrbitControls.js',
    loader: 'https://esm.sh/three@0.170.0/examples/jsm/loaders/GLTFLoader.js',
  },
];

let cachedThreePromise = null;
let activeSession = null;
let sessionCounter = 0;

function ensureStyles() {
  if (document.getElementById('glb-viewer-styles')) return;
  const style = document.createElement('style');
  style.id = 'glb-viewer-styles';
  style.textContent = `
    .glbv-root {
      display: flex;
      flex-direction: column;
      gap: 10px;
      width: 100%;
      height: 100%;
      min-height: 440px;
      color: var(--text, #f1f5ff);
      font-family: inherit;
    }
    .glbv-info-strip {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
      padding: 10px 12px;
      background: var(--surface-2, rgba(22, 31, 50, 0.72));
      border: 1px solid var(--border, rgba(255, 255, 255, 0.08));
      border-radius: 10px;
      font-size: 12px;
    }
    .glbv-stat {
      display: inline-flex;
      align-items: center;
      gap: 5px;
      padding: 3px 9px;
      border-radius: 999px;
      background: rgba(255, 255, 255, 0.045);
      border: 1px solid rgba(255, 255, 255, 0.07);
      white-space: nowrap;
    }
    .glbv-stat-label {
      color: var(--muted, #8b9bb9);
    }
    .glbv-stat-val {
      color: var(--text, #f1f5ff);
      font-weight: 600;
      font-family: ui-monospace, SFMono-Regular, Consolas, "Cascadia Code", monospace;
    }
    .glbv-toolbar {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
      padding: 6px 10px;
      background: var(--surface, rgba(13, 18, 31, 0.88));
      border: 1px solid var(--border, rgba(255, 255, 255, 0.08));
      border-radius: 10px;
    }
    .glbv-group {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 6px;
    }
    .glbv-path {
      font-size: 12px;
      color: var(--muted, #8b9bb9);
      font-family: ui-monospace, SFMono-Regular, Consolas, monospace;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      max-width: 340px;
    }
    .glbv-pill {
      appearance: none;
      border: 1px solid var(--border-strong, rgba(255, 255, 255, 0.14));
      background: rgba(255, 255, 255, 0.04);
      color: var(--text, #f1f5ff);
      font-size: 12px;
      font-weight: 500;
      padding: 4px 10px;
      border-radius: 999px;
      cursor: pointer;
      transition: background 0.15s ease, border-color 0.15s ease, color 0.15s ease;
    }
    .glbv-pill:hover {
      background: var(--surface-hover, rgba(31, 44, 71, 0.85));
      border-color: rgba(99, 102, 241, 0.55);
    }
    .glbv-pill.active {
      background: rgba(99, 102, 241, 0.24);
      border-color: var(--primary, #6366f1);
      color: #e0e7ff;
    }
    .glbv-pill:disabled {
      opacity: 0.45;
      cursor: not-allowed;
    }
    .glbv-viewport {
      position: relative;
      flex: 1 1 auto;
      min-height: 360px;
      width: 100%;
      border-radius: 12px;
      overflow: hidden;
      border: 1px solid var(--border, rgba(255, 255, 255, 0.08));
      background:
        radial-gradient(circle at 50% 35%, rgba(56, 189, 248, 0.12), transparent 58%),
        radial-gradient(circle at 20% 80%, rgba(99, 102, 241, 0.14), transparent 55%),
        linear-gradient(180deg, #0b1020 0%, #05070e 100%);
    }
    .glbv-viewport canvas {
      display: block;
      width: 100%;
      height: 100%;
      outline: none;
    }
    .glbv-overlay {
      position: absolute;
      inset: 0;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      gap: 8px;
      padding: 20px;
      text-align: center;
      background: rgba(5, 7, 14, 0.58);
      backdrop-filter: blur(4px);
      pointer-events: none;
    }
    .glbv-overlay-card {
      max-width: 440px;
      padding: 16px 20px;
      border-radius: 12px;
      background: rgba(13, 18, 31, 0.92);
      border: 1px solid var(--border-strong, rgba(255, 255, 255, 0.14));
      box-shadow: 0 12px 32px rgba(0, 0, 0, 0.45);
      pointer-events: auto;
    }
    .glbv-overlay-title {
      font-size: 14px;
      font-weight: 600;
      color: var(--text, #f1f5ff);
      margin-bottom: 6px;
    }
    .glbv-overlay-desc {
      font-size: 12px;
      line-height: 1.55;
      color: var(--muted, #8b9bb9);
    }
    .glbv-hint {
      position: absolute;
      right: 10px;
      bottom: 8px;
      font-size: 11px;
      color: rgba(139, 155, 185, 0.75);
      background: rgba(5, 7, 14, 0.55);
      padding: 3px 8px;
      border-radius: 6px;
      pointer-events: none;
      user-select: none;
    }
  `;
  document.head.appendChild(style);
}

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function formatSizeMb(bytes) {
  const mb = bytes / (1024 * 1024);
  if (bytes === 0) return '0.00 MB';
  if (mb < 0.01) return `${mb.toFixed(4)} MB`;
  return `${mb.toFixed(2)} MB`;
}

function readPngResolution(bytes) {
  if (!bytes || bytes.byteLength < 24) return null;
  // PNG magic: 89 50 4E 47 0D 0A 1A 0A
  if (
    bytes[0] !== 0x89 ||
    bytes[1] !== 0x50 ||
    bytes[2] !== 0x4e ||
    bytes[3] !== 0x47 ||
    bytes[4] !== 0x0d ||
    bytes[5] !== 0x0a ||
    bytes[6] !== 0x1a ||
    bytes[7] !== 0x0a
  ) {
    return null;
  }
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const width = view.getUint32(16, false);
  const height = view.getUint32(20, false);
  if (!width || !height) return null;
  return `${width}×${height}`;
}

function decodeBase64Prefix(b64, maxBytes = 32) {
  try {
    const clean = b64.slice(0, Math.ceil((maxBytes * 4) / 3) + 4);
    const bin = atob(clean);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  } catch {
    return null;
  }
}

function parseGlbMetadata(arrayBuffer) {
  const byteLength = arrayBuffer.byteLength;
  const meta = {
    valid: false,
    error: null,
    version: null,
    byteLength,
    meshCount: 0,
    nodeCount: 0,
    materialCount: 0,
    imageCount: 0,
    maxVec3Count: 0,
    pngResolutions: [],
  };

  if (byteLength < 12) {
    meta.error = '文件过小，不是有效的 GLB 二进制文件';
    return meta;
  }

  const view = new DataView(arrayBuffer);
  const magic = view.getUint32(0, true);
  const version = view.getUint32(4, true);
  if (magic !== GLB_MAGIC) {
    meta.error = '文件头魔数不匹配 (非 glTF/GLB)';
    return meta;
  }
  if (version !== 2) {
    meta.error = `不支持的 GLB 版本: v${version}`;
    return meta;
  }
  meta.version = version;

  let jsonChunk = null;
  let binChunk = null;
  let offset = 12;

  while (offset + 8 <= byteLength) {
    const chunkLen = view.getUint32(offset, true);
    const chunkType = view.getUint32(offset + 4, true);
    const dataStart = offset + 8;
    const dataEnd = Math.min(dataStart + chunkLen, byteLength);

    if (chunkType === CHUNK_JSON && !jsonChunk) {
      const jsonBytes = new Uint8Array(arrayBuffer, dataStart, dataEnd - dataStart);
      const jsonText = new TextDecoder('utf-8').decode(jsonBytes);
      jsonChunk = JSON.parse(jsonText);
    } else if (chunkType === CHUNK_BIN && !binChunk) {
      binChunk = new Uint8Array(arrayBuffer, dataStart, dataEnd - dataStart);
    }
    offset = dataStart + chunkLen;
  }

  if (!jsonChunk) {
    meta.error = 'GLB 缺少 JSON chunk';
    return meta;
  }

  meta.valid = true;
  meta.meshCount = Array.isArray(jsonChunk.meshes) ? jsonChunk.meshes.length : 0;
  meta.nodeCount = Array.isArray(jsonChunk.nodes) ? jsonChunk.nodes.length : 0;
  meta.materialCount = Array.isArray(jsonChunk.materials) ? jsonChunk.materials.length : 0;
  meta.imageCount = Array.isArray(jsonChunk.images) ? jsonChunk.images.length : 0;

  let maxVec3 = 0;
  if (Array.isArray(jsonChunk.accessors)) {
    for (const acc of jsonChunk.accessors) {
      if (acc && acc.type === 'VEC3' && typeof acc.count === 'number' && acc.count > maxVec3) {
        maxVec3 = acc.count;
      }
    }
  }
  meta.maxVec3Count = maxVec3;

  const pngCounts = new Map();
  const bufferViews = Array.isArray(jsonChunk.bufferViews) ? jsonChunk.bufferViews : [];
  if (Array.isArray(jsonChunk.images)) {
    for (const img of jsonChunk.images) {
      if (!img) continue;
      let res = null;
      if (typeof img.bufferView === 'number' && binChunk && bufferViews[img.bufferView]) {
        const bv = bufferViews[img.bufferView];
        const bvOffset = bv.byteOffset || 0;
        const bvLen = bv.byteLength || 0;
        if (bvOffset + 24 <= binChunk.byteLength && bvLen >= 24) {
          const slice = new Uint8Array(
            binChunk.buffer,
            binChunk.byteOffset + bvOffset,
            Math.min(bvLen, 32)
          );
          res = readPngResolution(slice);
        }
      } else if (typeof img.uri === 'string' && img.uri.startsWith('data:image/png;base64,')) {
        const prefix = decodeBase64Prefix(img.uri.slice('data:image/png;base64,'.length));
        res = readPngResolution(prefix);
      }
      if (res) {
        pngCounts.set(res, (pngCounts.get(res) || 0) + 1);
      }
    }
  }

  meta.pngResolutions = Array.from(pngCounts.entries()).map(([res, count]) =>
    count > 1 ? `${res} ×${count}` : res
  );

  return meta;
}

function renderMetadataStrip(stripEl, meta) {
  if (!meta.valid) {
    stripEl.innerHTML = `
      <span class="glbv-stat"><span class="glbv-stat-label">大小</span><span class="glbv-stat-val">${escapeHtml(formatSizeMb(meta.byteLength))}</span></span>
      <span class="glbv-stat"><span class="glbv-stat-label">解析提示</span><span class="glbv-stat-val">${escapeHtml(meta.error || '未知错误')}</span></span>
    `;
    return;
  }

  const pngText = meta.pngResolutions.length > 0 ? meta.pngResolutions.join(', ') : '无';
  const items = [
    ['大小', formatSizeMb(meta.byteLength)],
    ['Mesh', String(meta.meshCount)],
    ['Node', String(meta.nodeCount)],
    ['材质', String(meta.materialCount)],
    ['贴图', String(meta.imageCount)],
    ['最大 VEC3 顶点', meta.maxVec3Count.toLocaleString()],
    ['内嵌 PNG', pngText],
  ];

  stripEl.innerHTML = items
    .map(
      ([label, val]) =>
        `<span class="glbv-stat"><span class="glbv-stat-label">${escapeHtml(label)}</span><span class="glbv-stat-val">${escapeHtml(val)}</span></span>`
    )
    .join('');
}

function withTimeout(promise, ms, label) {
  let timer = null;
  const timeout = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`${label} 加载超时 (${ms}ms)`)), ms);
  });
  return Promise.race([promise, timeout]).finally(() => clearTimeout(timer));
}

async function loadThreeModules() {
  if (cachedThreePromise) return cachedThreePromise;

  cachedThreePromise = (async () => {
    let lastError = null;
    for (const provider of THREE_CDN_PROVIDERS) {
      try {
        const [THREE, controlsMod, loaderMod] = await withTimeout(
          Promise.all([
            import(provider.three),
            import(provider.controls),
            import(provider.loader),
          ]),
          12000,
          provider.name
        );
        const OrbitControls = controlsMod.OrbitControls;
        const GLTFLoader = loaderMod.GLTFLoader;
        if (THREE && OrbitControls && GLTFLoader) {
          return { THREE, OrbitControls, GLTFLoader, provider: provider.name };
        }
      } catch (err) {
        lastError = err;
      }
    }
    cachedThreePromise = null;
    throw lastError || new Error('无法从 CDN 加载 Three.js');
  })();

  return cachedThreePromise;
}

function disposeObject3D(root) {
  if (!root) return;
  const disposedTextures = new Set();
  const disposeMaterial = (mat) => {
    if (!mat) return;
    for (const key of Object.keys(mat)) {
      const val = mat[key];
      if (val && typeof val === 'object' && val.isTexture && !disposedTextures.has(val)) {
        disposedTextures.add(val);
        val.dispose();
      }
    }
    if (typeof mat.dispose === 'function') mat.dispose();
  };

  root.traverse((obj) => {
    if (obj.geometry && typeof obj.geometry.dispose === 'function') {
      obj.geometry.dispose();
    }
    if (obj.material) {
      if (Array.isArray(obj.material)) {
        obj.material.forEach(disposeMaterial);
      } else {
        disposeMaterial(obj.material);
      }
    }
  });
}

function setWireframe(root, enabled) {
  if (!root) return;
  root.traverse((obj) => {
    if (!obj.isMesh || !obj.material) return;
    const mats = Array.isArray(obj.material) ? obj.material : [obj.material];
    for (const mat of mats) {
      if ('wireframe' in mat) {
        mat.wireframe = enabled;
      }
    }
  });
}

function fitCameraToModel(THREE, camera, controls, model, grid) {
  const box = new THREE.Box3().setFromObject(model);
  if (box.isEmpty()) {
    camera.position.set(2.5, 2.0, 2.5);
    controls.target.set(0, 0, 0);
    controls.update();
    return;
  }

  const size = box.getSize(new THREE.Vector3());
  const center = box.getCenter(new THREE.Vector3());

  // Center X/Z at origin and place model base on y = 0
  model.position.x -= center.x;
  model.position.z -= center.z;
  model.position.y -= box.min.y;

  const maxDim = Math.max(size.x, size.y, size.z, 0.001);
  const fovRad = (camera.fov * Math.PI) / 180;
  const dist = (maxDim / 2) / Math.tan(fovRad / 2) * 1.85;

  const targetY = size.y * 0.5;
  controls.target.set(0, targetY, 0);
  camera.near = Math.max(maxDim / 1000, 0.001);
  camera.far = Math.max(maxDim * 100, 100);
  camera.position.set(dist * 0.72, targetY + dist * 0.48, dist * 0.72);
  camera.updateProjectionMatrix();
  controls.update();

  if (grid) {
    const gridScale = Math.max(maxDim * 2.2, 1) / 10;
    grid.scale.set(gridScale, 1, gridScale);
  }
}

function centerModelOnly(THREE, model) {
  const box = new THREE.Box3().setFromObject(model);
  if (box.isEmpty()) return;
  const center = box.getCenter(new THREE.Vector3());
  model.position.x -= center.x;
  model.position.z -= center.z;
  model.position.y -= box.min.y;
}

export function disposeGlbViewer() {
  sessionCounter += 1;
  const session = activeSession;
  activeSession = null;
  if (!session) return;

  if (session.rafId != null) {
    cancelAnimationFrame(session.rafId);
  }
  if (session.resizeObserver) {
    session.resizeObserver.disconnect();
  }
  if (session.controls && typeof session.controls.dispose === 'function') {
    session.controls.dispose();
  }
  if (session.currentModel) {
    if (session.scene) session.scene.remove(session.currentModel);
    disposeObject3D(session.currentModel);
  }
  if (session.grid) {
    if (session.scene) session.scene.remove(session.grid);
    disposeObject3D(session.grid);
  }
  if (session.renderer) {
    session.renderer.dispose();
    if (session.renderer.domElement && session.renderer.domElement.parentNode) {
      session.renderer.domElement.parentNode.removeChild(session.renderer.domElement);
    }
  }
}

export async function openGlbViewer(containerEl, { packId, relPath, rawUrl, lodUrls = [] } = {}) {
  disposeGlbViewer();
  if (!containerEl) return;

  ensureStyles();
  const mySessionId = ++sessionCounter;
  const session = {
    id: mySessionId,
    rafId: null,
    resizeObserver: null,
    renderer: null,
    scene: null,
    camera: null,
    controls: null,
    grid: null,
    currentModel: null,
    wireframe: false,
    showGrid: true,
    autoRotate: true,
    threeCtx: null,
  };
  activeSession = session;

  const hasLodSwitcher = Array.isArray(lodUrls) && lodUrls.length > 1;
  const initialLodIndex = hasLodSwitcher
    ? Math.max(
        0,
        lodUrls.findIndex((item) => item && item.url === rawUrl)
      )
    : -1;

  const titleLabel = [packId, relPath].filter(Boolean).join(' / ') || 'GLB 模型预览';

  containerEl.innerHTML = `
    <div class="glbv-root">
      <div class="glbv-info-strip" data-role="info">
        <span class="glbv-stat"><span class="glbv-stat-label">状态</span><span class="glbv-stat-val">正在读取 GLB 元数据…</span></span>
      </div>
      <div class="glbv-toolbar">
        <div class="glbv-group">
          ${
            hasLodSwitcher
              ? lodUrls
                  .map(
                    (lod, idx) =>
                      `<button type="button" class="glbv-pill${idx === initialLodIndex ? ' active' : ''}" data-lod-idx="${idx}">${escapeHtml(lod.label || `LOD${idx}`)}</button>`
                  )
                  .join('')
              : `<span class="glbv-path" title="${escapeHtml(titleLabel)}">${escapeHtml(titleLabel)}</span>`
          }
        </div>
        <div class="glbv-group">
          <button type="button" class="glbv-pill active" data-toggle="grid">网格</button>
          <button type="button" class="glbv-pill" data-toggle="wireframe">线框</button>
          <button type="button" class="glbv-pill active" data-toggle="autorotate">自动旋转</button>
          <button type="button" class="glbv-pill" data-action="reset">重置视角</button>
        </div>
      </div>
      <div class="glbv-viewport" data-role="viewport">
        <div class="glbv-overlay" data-role="overlay">
          <div class="glbv-overlay-card">
            <div class="glbv-overlay-title">正在初始化 3D 视口…</div>
            <div class="glbv-overlay-desc">正在加载模型与 Three.js 渲染引擎</div>
          </div>
        </div>
        <div class="glbv-hint">左键旋转 · 右键平移 · 滚轮缩放</div>
      </div>
    </div>
  `;

  const infoEl = containerEl.querySelector('[data-role="info"]');
  const viewportEl = containerEl.querySelector('[data-role="viewport"]');
  const overlayEl = containerEl.querySelector('[data-role="overlay"]');
  const gridBtn = containerEl.querySelector('[data-toggle="grid"]');
  const wireBtn = containerEl.querySelector('[data-toggle="wireframe"]');
  const rotateBtn = containerEl.querySelector('[data-toggle="autorotate"]');
  const resetBtn = containerEl.querySelector('[data-action="reset"]');
  const lodBtns = Array.from(containerEl.querySelectorAll('[data-lod-idx]'));

  const setOverlay = (title, desc) => {
    if (!overlayEl) return;
    if (!title) {
      overlayEl.style.display = 'none';
      return;
    }
    overlayEl.style.display = 'flex';
    overlayEl.innerHTML = `
      <div class="glbv-overlay-card">
        <div class="glbv-overlay-title">${escapeHtml(title)}</div>
        <div class="glbv-overlay-desc">${escapeHtml(desc || '')}</div>
      </div>
    `;
  };

  let activeBuffer = null;
  let loadSeq = 0;

  async function fetchGlbBuffer(url) {
    const resp = await fetch(url);
    if (!resp.ok) {
      throw new Error(`HTTP ${resp.status} ${resp.statusText}`);
    }
    return resp.arrayBuffer();
  }

  function parseAndMountModel(arrayBuffer, fitCamera) {
    if (!session.threeCtx || !session.scene) return;
    const { THREE, GLTFLoader } = session.threeCtx;
    const loader = new GLTFLoader();
    const seq = ++loadSeq;

    loader.parse(
      arrayBuffer.slice(0),
      '',
      (gltf) => {
        if (sessionCounter !== mySessionId || seq !== loadSeq) {
          disposeObject3D(gltf.scene);
          return;
        }
        if (session.currentModel) {
          session.scene.remove(session.currentModel);
          disposeObject3D(session.currentModel);
          session.currentModel = null;
        }
        const model = gltf.scene || (gltf.scenes && gltf.scenes[0]);
        if (!model) {
          setOverlay('模型场景为空', 'GLB 文件中未包含可渲染的场景节点。');
          return;
        }
        session.currentModel = model;
        session.scene.add(model);
        setWireframe(model, session.wireframe);
        if (fitCamera) {
          fitCameraToModel(THREE, session.camera, session.controls, model, session.grid);
        } else {
          centerModelOnly(THREE, model);
        }
        setOverlay(null);
      },
      (err) => {
        if (sessionCounter !== mySessionId || seq !== loadSeq) return;
        setOverlay('3D 模型解析失败', err?.message || String(err));
      }
    );
  }

  // Wire toolbar controls
  gridBtn?.addEventListener('click', () => {
    session.showGrid = !session.showGrid;
    gridBtn.classList.toggle('active', session.showGrid);
    if (session.grid) session.grid.visible = session.showGrid;
  });

  wireBtn?.addEventListener('click', () => {
    session.wireframe = !session.wireframe;
    wireBtn.classList.toggle('active', session.wireframe);
    setWireframe(session.currentModel, session.wireframe);
  });

  rotateBtn?.addEventListener('click', () => {
    session.autoRotate = !session.autoRotate;
    rotateBtn.classList.toggle('active', session.autoRotate);
    if (session.controls) session.controls.autoRotate = session.autoRotate;
  });

  resetBtn?.addEventListener('click', () => {
    if (session.threeCtx && session.currentModel && session.camera && session.controls) {
      fitCameraToModel(
        session.threeCtx.THREE,
        session.camera,
        session.controls,
        session.currentModel,
        session.grid
      );
    }
  });

  if (hasLodSwitcher) {
    lodBtns.forEach((btn) => {
      btn.addEventListener('click', async () => {
        const idx = Number(btn.dataset.lodIdx);
        const target = lodUrls[idx];
        if (!target || !target.url) return;

        lodBtns.forEach((b) => b.classList.toggle('active', b === btn));
        const mySeq = ++loadSeq;
        if (session.threeCtx) {
          setOverlay(`正在切换至 ${target.label || `LOD${idx}`}…`, '读取模型数据并更新渲染');
        }

        try {
          const buf = await fetchGlbBuffer(target.url);
          if (sessionCounter !== mySessionId || mySeq !== loadSeq) return;
          activeBuffer = buf;
          const meta = parseGlbMetadata(buf);
          renderMetadataStrip(infoEl, meta);
          if (session.threeCtx) {
            // Keep current camera angle when comparing LODs for instant visual diff
            parseAndMountModel(buf, false);
          }
        } catch (err) {
          if (sessionCounter !== mySessionId) return;
          renderMetadataStrip(infoEl, {
            valid: false,
            byteLength: 0,
            error: `读取失败: ${err.message}`,
          });
          setOverlay('LOD 加载失败', err.message);
        }
      });
    });
  }

  // Step 1: Always fetch GLB ArrayBuffer & parse metadata locally first (works 100% offline)
  const initialUrl = hasLodSwitcher && lodUrls[initialLodIndex]?.url ? lodUrls[initialLodIndex].url : rawUrl;
  try {
    activeBuffer = await fetchGlbBuffer(initialUrl);
    if (sessionCounter !== mySessionId) return;
    const meta = parseGlbMetadata(activeBuffer);
    renderMetadataStrip(infoEl, meta);
  } catch (err) {
    if (sessionCounter !== mySessionId) return;
    renderMetadataStrip(infoEl, {
      valid: false,
      byteLength: 0,
      error: `拉取 GLB 失败: ${err.message}`,
    });
    setOverlay('无法读取 GLB 文件', err.message);
    return;
  }

  // Step 2: Dynamically load Three.js + OrbitControls + GLTFLoader from CDN with graceful offline fallback
  let threeCtx;
  try {
    threeCtx = await loadThreeModules();
  } catch (err) {
    if (sessionCounter !== mySessionId) return;
    setOverlay(
      '离线模式：3D WebGL 视口暂不可用',
      `无法连接 CDN 加载 Three.js（${err?.message || '网络不可达'}）。上方 GLB 二进制元数据已通过本地解析完整展示，LOD 切换仍可查看各级别元数据。`
    );
    return;
  }

  if (sessionCounter !== mySessionId) return;
  session.threeCtx = threeCtx;

  // Step 3: Initialize WebGLRenderer, scene, 3-point studio lighting, ground grid & OrbitControls
  const { THREE, OrbitControls } = threeCtx;
  let renderer;
  try {
    renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'high-performance' });
  } catch (err) {
    setOverlay('WebGL 初始化失败', err?.message || '当前浏览器环境不支持 WebGL 渲染。');
    return;
  }

  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = 1.1;

  const initW = Math.max(viewportEl.clientWidth, 320);
  const initH = Math.max(viewportEl.clientHeight, 320);
  renderer.setSize(initW, initH, false);
  viewportEl.insertBefore(renderer.domElement, viewportEl.firstChild);

  const scene = new THREE.Scene();

  // Soft 3-point studio lighting + hemisphere ambient fill
  const hemiLight = new THREE.HemisphereLight(0xdbeafe, 0x1e293b, 0.95);
  scene.add(hemiLight);

  const keyLight = new THREE.DirectionalLight(0xffffff, 2.0);
  keyLight.position.set(5, 8, 6);
  scene.add(keyLight);

  const fillLight = new THREE.DirectionalLight(0x93c5fd, 0.85);
  fillLight.position.set(-6, 4, 4);
  scene.add(fillLight);

  const rimLight = new THREE.DirectionalLight(0xc4b5fd, 1.15);
  rimLight.position.set(0, 6, -7);
  scene.add(rimLight);

  const grid = new THREE.GridHelper(10, 20, 0x6366f1, 0x1e293b);
  grid.visible = session.showGrid;
  scene.add(grid);

  const camera = new THREE.PerspectiveCamera(45, initW / initH, 0.01, 1000);
  camera.position.set(3, 2, 3);

  const controls = new OrbitControls(camera, renderer.domElement);
  controls.enableDamping = true;
  controls.dampingFactor = 0.06;
  controls.autoRotate = session.autoRotate;
  controls.autoRotateSpeed = 1.4;

  session.renderer = renderer;
  session.scene = scene;
  session.camera = camera;
  session.controls = controls;
  session.grid = grid;

  // Responsive resize observer
  const resizeObserver = new ResizeObserver((entries) => {
    if (sessionCounter !== mySessionId) return;
    for (const entry of entries) {
      const w = Math.max(Math.floor(entry.contentRect.width), 1);
      const h = Math.max(Math.floor(entry.contentRect.height), 1);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      renderer.setSize(w, h, false);
    }
  });
  resizeObserver.observe(viewportEl);
  session.resizeObserver = resizeObserver;

  // Render loop
  const animate = () => {
    if (sessionCounter !== mySessionId) return;
    session.rafId = requestAnimationFrame(animate);
    controls.update();
    renderer.render(scene, camera);
  };
  session.rafId = requestAnimationFrame(animate);

  // Mount initial GLB model
  if (activeBuffer) {
    parseAndMountModel(activeBuffer, true);
  }
}
