// Zero-build Browser ESM code editor enhancer for plain <textarea>

const INDENT = '    ';
const activeCleanups = new WeakMap();

function countLines(text) {
  let count = 1;
  for (let i = 0; i < text.length; i++) {
    if (text.charCodeAt(i) === 10) count += 1;
  }
  return count;
}

function getCursorLineCol(text, pos) {
  const safePos = Math.max(0, Math.min(pos || 0, text.length));
  let line = 1;
  let lastNewline = -1;
  for (let i = 0; i < safePos; i++) {
    if (text.charCodeAt(i) === 10) {
      line += 1;
      lastNewline = i;
    }
  }
  const col = safePos - lastNewline;
  return { line, col };
}

export function enhanceCodeEditor(textareaEl, gutterEl, statusEl, onSave) {
  if (!textareaEl) {
    return { refresh() {} };
  }

  // Clean up any previous binding on the same textarea to prevent duplicate listeners
  const prevCleanup = activeCleanups.get(textareaEl);
  if (prevCleanup) prevCleanup();

  let renderedLineCount = 0;

  function syncGutter() {
    if (!gutterEl) return;
    const totalLines = countLines(textareaEl.value);
    if (totalLines !== renderedLineCount) {
      const nums = new Array(totalLines);
      for (let i = 0; i < totalLines; i++) {
        nums[i] = String(i + 1);
      }
      gutterEl.textContent = nums.join('\n');
      renderedLineCount = totalLines;
    }
    gutterEl.scrollTop = textareaEl.scrollTop;
  }

  function updateStatus() {
    if (!statusEl) return;
    const val = textareaEl.value;
    const totalLines = countLines(val);
    const totalChars = val.length;
    const { line, col } = getCursorLineCol(val, textareaEl.selectionStart);
    statusEl.textContent = `行 ${line}, 列 ${col} · 总计 ${totalLines} 行 · ${totalChars} 字符`;
  }

  function refresh() {
    syncGutter();
    updateStatus();
  }

  function handleScroll() {
    if (gutterEl) {
      gutterEl.scrollTop = textareaEl.scrollTop;
    }
  }

  function handleKeyDown(e) {
    // Ctrl+S / Cmd+S -> save
    if ((e.ctrlKey || e.metaKey) && !e.altKey && e.key.toLowerCase() === 's') {
      e.preventDefault();
      if (typeof onSave === 'function') {
        onSave();
      }
      return;
    }

    // Tab / Shift+Tab -> insert or remove 4-space indentation
    if (e.key === 'Tab' && !e.ctrlKey && !e.metaKey && !e.altKey) {
      e.preventDefault();
      const value = textareaEl.value;
      const start = textareaEl.selectionStart;
      const end = textareaEl.selectionEnd;
      const selected = value.slice(start, end);
      const isMultiLine = selected.includes('\n');

      if (!e.shiftKey && !isMultiLine) {
        textareaEl.value = value.slice(0, start) + INDENT + value.slice(end);
        const nextPos = start + INDENT.length;
        textareaEl.selectionStart = nextPos;
        textareaEl.selectionEnd = nextPos;
      } else {
        const lineStart = value.lastIndexOf('\n', start - 1) + 1;
        const block = value.slice(lineStart, end);
        const lines = block.split('\n');

        let firstLineDelta = 0;
        let totalDelta = 0;
        const updatedLines = lines.map((line, idx) => {
          if (e.shiftKey) {
            const match = line.match(/^ {1,4}|\t/);
            if (!match) return line;
            const removed = match[0].length;
            if (idx === 0) firstLineDelta = -removed;
            totalDelta -= removed;
            return line.slice(removed);
          }
          if (idx === 0) firstLineDelta = INDENT.length;
          totalDelta += INDENT.length;
          return INDENT + line;
        });

        textareaEl.value = value.slice(0, lineStart) + updatedLines.join('\n') + value.slice(end);
        textareaEl.selectionStart = Math.max(lineStart, start + firstLineDelta);
        textareaEl.selectionEnd = Math.max(textareaEl.selectionStart, end + totalDelta);
      }

      textareaEl.dispatchEvent(new Event('input', { bubbles: true }));
      refresh();
    }
  }

  const handleCursorEvent = () => updateStatus();
  const handleInput = () => refresh();

  textareaEl.addEventListener('input', handleInput);
  textareaEl.addEventListener('scroll', handleScroll);
  textareaEl.addEventListener('keydown', handleKeyDown);
  textareaEl.addEventListener('keyup', handleCursorEvent);
  textareaEl.addEventListener('mouseup', handleCursorEvent);
  textareaEl.addEventListener('click', handleCursorEvent);
  textareaEl.addEventListener('focus', handleCursorEvent);
  textareaEl.addEventListener('select', handleCursorEvent);

  const cleanup = () => {
    textareaEl.removeEventListener('input', handleInput);
    textareaEl.removeEventListener('scroll', handleScroll);
    textareaEl.removeEventListener('keydown', handleKeyDown);
    textareaEl.removeEventListener('keyup', handleCursorEvent);
    textareaEl.removeEventListener('mouseup', handleCursorEvent);
    textareaEl.removeEventListener('click', handleCursorEvent);
    textareaEl.removeEventListener('focus', handleCursorEvent);
    textareaEl.removeEventListener('select', handleCursorEvent);
    activeCleanups.delete(textareaEl);
  };
  activeCleanups.set(textareaEl, cleanup);

  refresh();
  return { refresh };
}
