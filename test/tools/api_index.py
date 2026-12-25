#!/usr/bin/env python3
"""脚本能用的公开接口（api/ 下所有类和方法）的紧凑清单。写脚本前先查这里，查不到的就是没有。

  python test/tools/api_index.py                      生成 build/ai-api-index/（没变就不重做）
  python test/tools/api_index.py find Bodies.create   查类、方法、字段、修改点，带源码行号
  python test/tools/api_index.py find 磁              名字里没有就查说明文字

index.txt 每个类一行；<包>.txt 是这个包的全部公开成员；hooks.txt 是修改点和信号。"""
import json, os, re, shutil, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
API = "com/gaodynasty/gdynworld/api"
CLASSES = ROOT / "build/classes/java/main" / API
SOURCES = ROOT / "src/main/java" / API
OUT = ROOT / "build/ai-api-index"
JDK = "Mods/.dev-tools/zulu21.54.109-ca-jdk21.0.13.0.3-win_x64/bin"
HOOK_ROOTS = ("src/main/java", "src/main/resources", "creation-expansion/src/main")
BOILER = {"equals", "hashCode", "toString", "values", "valueOf", "ordinal"}


def tool(name):
    """JDK 里的程序：先找和工程放在一起的那份，再看 JAVA_HOME、PATH。"""
    exe = name + (".exe" if os.name == "nt" else "")
    homes = [ROOT.parent.parent / JDK] + ([Path(os.environ["JAVA_HOME"]) / "bin"] if os.environ.get("JAVA_HOME") else [])
    for h in homes:
        if (h / exe).exists():
            return str(h / exe)
    found = shutil.which(name)
    if not found:
        raise SystemExit(f"找不到 {name}，装 JDK 21 或者设好 JAVA_HOME")
    return found


# ---- 源码：行号、参数名、说明 ----

TOKEN = re.compile(r'/\*.*?\*/|//[^\n]*|"""(?:\\.|.)*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])+\'', re.S)
ANNOTATION = re.compile(r"@(?!interface\b)\w[\w.]*(?:\s*\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\))?")
TYPE_DECL = re.compile(r"(?:^|\s)(class|interface|enum|record|@interface)\s+(\w+)")


def blank(m):
    return re.sub(r"[^\n]", " ", m if isinstance(m, str) else m[0])


def split_top(text):
    """按最外层的逗号切开。"""
    out, depth, start = [], 0, 0
    for i, c in enumerate(text):
        if c in "<([{":
            depth += 1
        elif c in ">)]}":
            depth -= 1
        elif c == "," and not depth:
            out.append(text[start:i])
            start = i + 1
    out.append(text[start:])
    return [x.strip() for x in out if x.strip()]


def erase(t):
    """只留最后一段类型名，用来和 javap 的签名对上。"""
    while "<" in t:
        n = re.sub(r"<[^<>]*>", "", t)
        if n == t:
            break
        t = n
    return re.sub(r"(?:\w+[.$])+", "", t).replace("...", "[]").replace(" ", "")


def first_sentence(doc):
    text = re.sub(r"(?m)^\s*\*? ?", "", doc[3:-2])
    text = re.split(r"<p>|<pre>|<ul>|\n\s*\n|(?m:^@)", text.strip())[0]
    text = re.sub(r"\{@\w+\s+([^{}]*)\}", lambda m: (m[1].split(None, 1)[1] if m[0].startswith("{@link") and " " in m[1].strip()
                                                      and "(" not in m[1] else m[1]).lstrip("#").replace("#", "."), text)
    text = re.sub(r"\s+", " ", re.sub(r"</?\w+[^>]*>", "", text)).strip()
    text = re.split(r"(?<=。)|(?<=\.) (?=[A-Z])", text)[0].rstrip("。")
    return text if len(text) <= 160 else text[:160] + "…"


def parse(path):
    """{嵌套类名: {line, doc, head, members: [(名字, 参数类型或 None, 参数名, 行, 说明, 原文)]}}。"""
    text = path.read_text("utf8")
    docs = [(m.start(), m.end()) for m in TOKEN.finditer(text) if m[0].startswith("/**")]
    code = ANNOTATION.sub(blank, TOKEN.sub(blank, text))
    out, stack = {}, [["file", None, False, 0]]   # [种类, 类名, 在初始化式里, 外面的括号深度]
    start = paren = d = 0
    lines = [m.start() for m in re.finditer("\n", text)]
    from bisect import bisect_left

    def declare(a, b):
        """a..b 之间的一条声明：返回 (开头位置, 说明)。"""
        nonlocal d
        first = a + len(code[a:b]) - len(code[a:b].lstrip())
        while d < len(docs) and docs[d][1] <= a:
            d += 1
        doc, k = "", d
        while k < len(docs) and docs[k][1] <= b:
            if docs[k][0] >= a and docs[k][1] <= first:
                doc = first_sentence(text[docs[k][0]:docs[k][1]])
            k += 1
        return first, doc

    def member(a, b):
        cls = stack[-1][1]
        first, doc = declare(a, b)
        decl = code[first:b]
        m = re.search(r"(\w+)\s*\(", decl)
        if m:
            depth, end = 0, m.end() - 1
            for end in range(m.end() - 1, len(decl)):
                depth += {"(": 1, ")": -1}.get(decl[end], 0)
                if not depth:
                    break
            types, names = params(decl[m.end():end])
            out[cls]["members"].append((m[1], types, names, bisect_left(lines, first + m.start()) + 1, doc, " ".join(text[first:b].split())))
        else:
            for m in re.finditer(r"(\w+)\s*(?:\[\])?\s*(?=,|$)", re.sub(r"<[^<>]*(?:<[^<>]*(?:<[^<>]*>)?[^<>]*>)*[^<>]*>", lambda g: " " * len(g[0]), decl)):
                out[cls]["members"].append((m[1], None, [], bisect_left(lines, first + m.start()) + 1, doc, ""))

    for m in re.finditer(r"[{}();=]", code):
        c, i = m[0], m.start()
        top = stack[-1]
        if top[0] == "constants" and c == ";" and not paren:   # 枚举的常量到第一个分号为止
            top[0], start = "enum", i + 1
            continue
        body = top[0] not in ("file", "other", "constants")
        if c == "(":
            paren += 1
        elif c == ")":
            paren -= 1
        elif c == "=":
            if body and not paren and not top[2]:
                member(start, i)
                top[2] = i
        elif c == ";":
            if paren:
                continue
            if body and not top[2] and code[start:i].strip():
                member(start, i)
            elif body and top[2]:   # A = 1, B = 2;
                for x in split_top(code[top[2]:i])[1:]:
                    if re.match(r"\w+\s*(=|$)", x):
                        out[top[1]]["members"].append((re.match(r"\w+", x)[0], None, [], bisect_left(lines, code.index(x, top[2])) + 1, "", ""))
            top[2] = False
            start = i + 1
        elif c == "{":
            t = TYPE_DECL.search(code[start:i]) if top[0] not in ("other", "constants") and not paren and not top[2] else None
            if t:
                name = (top[1] + "." if top[1] else "") + t[2]
                first, doc = declare(start, i)
                head = " ".join(code[start + t.end():i].split())
                out[name] = {"line": bisect_left(lines, start + t.start(2)) + 1, "doc": doc, "head": head, "kind": t[1], "members": []}
                stack.append(["constants" if t[1] == "enum" else t[1], name, False, paren])
            else:
                if body and not paren and not top[2] and code[start:i].strip() not in ("static", "") and "(" in code[start:i]:
                    member(start, i)
                stack.append(["other", top[1], False, paren])
            paren, start = 0, i + 1
        elif len(stack) > 1:
            paren = stack.pop()[3]
            if not paren and not stack[-1][2]:
                start = i + 1
    return out


def params(text):
    types, names = [], []
    for p in split_top(re.sub(r"\bfinal\s+", "", text)):
        m = re.match(r"(.*?)\s*(\w+)\s*((?:\[\])*)$", " ".join(p.split()))
        types.append(m[1] + m[3])
        names.append(m[2])
    return types, names


# ---- 编译结果 ----

def simple(text):
    """去掉包名，$ 换成点。"""
    text = re.sub(r"\b(?:[a-z_]\w*\.)+(?=[A-Z])", "", text)
    return re.sub(r"(?<=\w)\$(?=\w)", ".", text)


def javap():
    files = sorted(os.path.relpath(os.path.join(d, n), CLASSES) for d, _, names in os.walk(CLASSES) for n in names
                   if n.endswith(".class") and not re.search(r"\$\d|package-info", n))
    exe = tool("javap")   # 命令行有长度上限，它又不认参数文件，分几批同时跑
    parts = [files[i::4] for i in range(4)]
    run = lambda part: subprocess.run([exe, "-protected", *part], cwd=CLASSES, capture_output=True, text=True, encoding="utf8", errors="replace")
    with ThreadPoolExecutor(4) as pool:
        done = list(pool.map(run, parts))
    for p in done:
        if p.returncode:
            raise SystemExit("javap 失败：" + p.stderr[:500])
    return "\n".join(p.stdout for p in done)


def head_of(line, name, src):
    """类的那一行。"""
    line = simple(line.rstrip(" {"))
    line = re.sub(r"\b(public|static|strictfp) ", "", line)
    short = name
    if src and src["kind"] == "record":
        return "record " + short + simple(re.sub(r"(?<=\()\s+|\s+(?=[,)])", "", re.sub(r"\.\s+", ".", " ".join(ANNOTATION.sub("", src["head"]).split()))))
    line = re.sub(r"^(?:final )?class (\S+?) ?extends Enum<.*?>", r"enum \1", line).replace("final enum", "enum")
    if "extends Annotation" in line or "implements Annotation" in line or (src and src["kind"] == "@interface"):
        return "@interface " + short
    return line.replace("abstract interface", "interface")


def collect():
    parsed, classes = {}, []
    blocks = re.findall(r"^(?:Compiled from \"[^\"]*\"\n)?((?:\w+ )*(?:class|interface) [^\n]*\{)\n(.*?)^\}", javap(), re.M | re.S)
    hidden = {re.search(r"(?:class|interface) ([\w.$]+)", h)[1] for h, _ in blocks if not h.startswith("public ")}
    for head, body in blocks:
        full = re.search(r"(?:class|interface) ([\w.$]+)", head)[1]
        if full in hidden or any(full.startswith(h + "$") for h in hidden):
            continue
        if "CustomPacketPayload" in head:   # 网络包，脚本用不着
            continue
        package, name = re.match(r"com\.gaodynasty\.gdynworld\.api\.(?:([\w.]+)\.)?([A-Z][\w$]*)$", full).groups()
        name = name.replace("$", ".")
        file = SOURCES / (package or "").replace(".", "/") / (name.split(".")[0] + ".java")
        if file not in parsed:
            parsed[file] = parse(file) if file.exists() else {}
        src = parsed[file].get(name)
        record = src and src["kind"] == "record"
        parts = split_top(re.sub(r"^<.*?>(?=\()", "", src["head"])[1:].split(")")[0]) if record else []
        fields = {p.split()[-1] for p in parts}
        members, constants = [], []
        for raw in body.splitlines():
            raw = raw.strip()
            if not raw.endswith(";") or raw == "static {};":
                continue
            raw = re.sub(r"\) throws .*", ")", raw.rstrip(";"))
            raw = re.sub(r"\b(public|final|synchronized|native|transient|volatile|strictfp) ", "", raw)
            if "interface " in head:
                raw = raw.replace("abstract ", "")
            text, line, doc = simple(raw), 0, ""
            m = re.match(r"(.*?)([\w.$]+)\((.*)\)$", text)
            if m:
                who = m[2].split(".")[-1]
                types = split_top(m[3])
                if who in BOILER or who.startswith("lambda$") or "$" in who:
                    continue
                if record and (not types and who in fields or who == name.split(".")[-1] and len(types) == len(parts)):
                    continue
                want = [erase(t) for t in types]
                same = [x for x in src["members"] if x[1] is not None and x[0] == who and len(x[1]) == len(types)] if src else []
                hit = next((x for x in same if [erase(t) for t in x[1]] == want), same[0] if len(same) == 1 else None)
                if hit:
                    line, doc = hit[3], hit[4]
                    types = [f"{t} {n}" for t, n in zip(types, hit[2])]
                elif who == name.split(".")[-1] and not types:
                    if not src or src["kind"] != "class":
                        continue
                    line = src["line"]
                text = f"{m[1]}{who}({', '.join(types)})"
                if hit and " default " in hit[5]:
                    text += " default " + hit[5].split(" default ", 1)[1]
            else:
                who = text.split()[-1]
                hit = next((x for x in src["members"] if x[1] is None and x[0] == who), None) if src else None
                if hit:
                    line, doc = hit[3], hit[4]
                if src and src["kind"] == "enum" and text.startswith("static " + name + " ") and not hit:
                    constants.append(who)
                    continue
            members.append([who, text, line, doc])
        classes.append({"name": name, "package": package or "api", "file": file.relative_to(ROOT).as_posix(), "line": src["line"] if src else 1,
                        "doc": src["doc"] if src else "", "head": head_of(head, name, src), "constants": constants, "members": members})
    classes.sort(key=lambda c: (c["package"], c["name"]))
    return classes


def hooks():
    """修改点（登记的、行为树节点、步骤）和信号，静态搜源码里的字面量。"""
    out = {}
    patterns = [("修改点", r'(?:HookPoints\.)?\bdeclare\(\s*(\w+|"[\w.-]+:[\w./-]+")\s*,[^;]*;[ \t]*(?://\s*([^\n]*))?', "@Around(\"tree:%s\")"),
                ("修改点", r'(?:HookPoints\.wrap|treeSlot)\([^;]*?"([\w.-]+:[\w./-]+)"', "@Around(\"tree:%s\")"),
                ("树节点", r'\bNodes\.id\(\s*"([\w.-]+:[\w./-]+)"', "@Around(\"tree:%s\")"),
                ("步骤", r'\bStep\.mark\(\s*"([\w.-]+:[\w./-]+)"', "at = @At(step = \"%s\")"),
                ("信号", r'(\w+)\s*=\s*new (?:[\w.]+\.)?Signal<[^>]*>\(\s*"([\w.:/-]+)"', "")]
    for root in HOOK_ROOTS:
        for file in sorted((ROOT / root).rglob("*.java")):
            text = file.read_text("utf8", "replace")
            if not any(k in text for k in ("declare(", "HookPoints.wrap", "treeSlot(", "Nodes.id(", "Step.mark(", "new Signal<")):
                continue
            code = re.sub(r"/\*.*?\*/", blank, text, flags=re.S)   # 注释里的例子不算
            for kind, pattern, use in patterns:
                for m in re.finditer(pattern, code):
                    at = f"{file.relative_to(ROOT).as_posix()}:{code.count(chr(10), 0, m.start()) + 1}"
                    if kind == "信号":
                        of = re.findall(r"\bSignal<([^=;()]*)>\s+\w+\s*=", code[:m.end()])   # A = …, B = …; 共用一个类型
                        key, value = f"{file.stem}.{m[1]}", f"Signal<{of[-1] if of else '?'}>  {m[2]}"
                    else:
                        note = (m[2] or "").strip() if m.lastindex and m.lastindex > 1 else ""
                        key = m[1].strip('"')
                        if ":" not in key:   # declare(HOOK, …)，ID 在同一个文件的常量里
                            c = re.search(rf'\bString {key}\s*=\s*"([^"]+)"', code)
                            if not c:
                                continue
                            key = c[1]
                        value = (use % key) + ("  " + note if note else "")
                    old = out.get(key)
                    if not old or len(value) > len(old[2]):   # 带说明的那处优先
                        out[key] = [kind, key, value, at]
    order = ["修改点", "树节点", "步骤", "信号"]
    return sorted(out.values(), key=lambda h: (order.index(h[0]), h[1]))


def stamp():
    """编译结果、源码和这个脚本自己的文件数和最新时间。"""
    out = []
    for top, ext in [(CLASSES, ".class"), (SOURCES, ".java")] + [(ROOT / r, ".java") for r in HOOK_ROOTS]:
        count = latest = 0
        for d, _, names in os.walk(top):
            for n in names:
                if n.endswith(ext):
                    count += 1
                    latest = max(latest, os.stat(os.path.join(d, n)).st_mtime)
        out += [count, latest]
    return out + [os.stat(__file__).st_mtime]


def build(force=False):
    """要重做时才重做。返回清单目录。"""
    if not CLASSES.is_dir():
        raise SystemExit("还没编译过：先跑 ./gradlew.bat compileJava")
    now, mark = stamp(), OUT / "index.json"
    if not force and mark.exists():
        try:
            if json.loads(mark.read_text("utf8"))["stamp"] == now:
                return OUT
        except (ValueError, KeyError):
            pass
    classes, points = collect(), hooks()
    OUT.mkdir(parents=True, exist_ok=True)
    packages = {}
    for c in classes:
        packages.setdefault(c["package"], []).append(c)
    rows = [f"api/ 的公开类，共 {len(classes)} 个。成员在同目录的 <包>.txt，修改点在 hooks.txt；查一个用 python test/tools/api_index.py find 名字"]
    for package, group in packages.items():
        rows.append(f"\n[{package}]  → {package}.txt")
        rows += [c["name"] + ("  " + c["doc"] if c["doc"] else "") for c in group]
        body = []
        for c in group:
            body.append(c["head"])
            if c["constants"]:
                body.append("  " + ", ".join(c["constants"]))
            body += ["  " + m[1] for m in c["members"]]
        (OUT / f"{package}.txt").write_text("\n".join(body) + "\n", "utf8", newline="\n")
    (OUT / "index.txt").write_text("\n".join(rows) + "\n", "utf8", newline="\n")
    (OUT / "hooks.txt").write_text("\n".join(f"{k}  {i}  {v}  {at}" for k, i, v, at in points) + "\n", "utf8", newline="\n")
    mark.write_text(json.dumps({"stamp": now, "classes": classes, "hooks": points}, ensure_ascii=False), "utf8")
    return OUT


def find(text, limit=40):
    """名字里带 text 的类、成员和修改点；一个都没有就查说明文字。可以写 类.成员。"""
    build()
    data = json.loads((OUT / "index.json").read_text("utf8"))
    text = text.strip().replace("$", ".").replace("#", ".").rstrip("()").lower()
    owner, _, member = text.rpartition(".")
    hits = []   # (先后, 类, 要列的成员)
    for c in data["classes"]:
        name = c["name"].lower()
        last = name.rsplit(".", 1)[-1]
        if owner and (name == owner or name.endswith("." + owner)):
            some = [m for m in c["members"] if member in m[0].lower()] or [m for m in c["constants"] if member in m.lower()] and [["", ", ".join(c["constants"]), c["line"], ""]]
            if some:
                some.sort(key=lambda m: m[0].lower() != member)
                hits.append((0, c, some))
                continue
        if name == text or last == text:
            hits.append((1, c, c["members"]))
        elif not owner or text in name:
            some = [m for m in c["members"] if text in m[0].lower()]
            if text in name:
                hits.append((3, c, some))
            elif some:
                hits.append((2 if any(m[0].lower() == text for m in some) else 4, c, some))
    points = [h for h in data["hooks"] if text in h[1].lower()]
    if not hits and not points:
        for c in data["classes"]:
            some = [m for m in c["members"] if text in m[3].lower()]
            if text in c["doc"].lower() or some:
                hits.append((5, c, some))
        points = [h for h in data["hooks"] if text in h[2].lower()]
    if not hits and not points:
        same = [c for c in data["classes"] if owner and c["name"].lower() == owner]
        return f"没有叫 {text} 的公开接口" + "".join(f"。{c['name']} 里有：" + "、".join(dict.fromkeys(m[0] for m in c["members"])) for c in same)
    out, left = [], 0
    for _, c, members in sorted(hits, key=lambda h: h[0]):
        for i, row in enumerate([None] + members):
            if len(out) >= limit:
                left += 1
            elif row is None:
                out.append(f"{c['file']}:{c['line']}  {c['head']}" + ("  — " + c["doc"] if c["doc"] else ""))
                if c["constants"] and not members:
                    out.append("    " + ", ".join(c["constants"]))
            else:
                out.append(f"  :{row[2] or '?'}  {row[1]}" + ("  — " + row[3] if row[3] else ""))
    out += [f"{h[0]}  {h[1]}  {h[2]}  {h[3]}" for h in points[:10]]
    if left:
        out.append(f"还有 {left} 行没列，写具体一点，或者看 {OUT.relative_to(ROOT).as_posix()}/{sorted(hits, key=lambda h: h[0])[0][1]['package']}.txt")
    if data["stamp"][3] > data["stamp"][1]:
        out.append("（源码比编译结果新，刚加的可能还查不到，编译后再查）")
    return "\n".join(out)


def main():
    sys.stdout.reconfigure(encoding="utf8", errors="replace")
    if len(sys.argv) >= 3 and sys.argv[1] == "find":
        print(find(" ".join(sys.argv[2:])))
        return
    if len(sys.argv) > 1:
        raise SystemExit(__doc__)
    folder = build()
    for f in sorted(folder.glob("*.txt")):
        text = f.read_text("utf8")
        print(f"{f.relative_to(ROOT).as_posix()}  {text.count(chr(10))} 行  {f.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    main()
