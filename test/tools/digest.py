#!/usr/bin/env python3
"""把一份游戏日志或崩溃报告折叠成「报错种类 × 次数 + 第一次的原文和堆栈 + 涉及的脚本」。

  python test/tools/digest.py build/test-slots/client-1/run/logs/latest.log
  python test/tools/digest.py <日志> --top 40     多列几种（默认 20）
  python test/tools/digest.py <日志> --json       给程序读"""
import argparse, json, re, sys
from pathlib import Path

HEAD = re.compile(r"\[([^\]]{5,40})\] \[([^\]]*)/(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)\] \[([^\]]*)\]: ?(.*)")
CRASH = "---- Minecraft Crash Report ----"
# 一行异常：可以带 Caused by / Suppressed / Exception in thread
THROWN = re.compile(r"\s*(?:(Caused by|Suppressed): |Exception in thread \"[^\"]*\" )?((?:[\w$]+\.)+[A-Z][\w$]*)(?::\s?(.*))?$")
FRAME = re.compile(r"\s+at ([^\s(]*/)?([\w$.<>]+)\(([^)]*)\)")
LOADER = "gdynworld-scripts/"   # 脚本类加载器的名字，堆栈里脚本的方法都带着
AFTER = re.compile(r"(?:Client script|Script) (\S+) (?:has no compiled classes|failed to compile)")   # 编译报错之后跟着的，内容重复
COMPILE = re.compile(r"(?:Client script|Script) (\S.*?): line (\d+): (.*)")
SCRIPT_ID = re.compile(r"(?<![\w/\\:.])([a-z0-9_.-]+:(?:[\w.-]+/)*[A-Z][\w$]*)(?![\w/])|(?<![\w:/\\])((?:[\w-]+[\\/])*[A-Z]\w*)\.java\b")
NAMED = re.compile(r"\b(?:Script|script|Skill|Interaction|@Update) ([\w$:./-]*[A-Z][\w$./]*)")
RANK = {"FATAL": 0, "ERROR": 1, "WARN": 2, "INFO": 3, "DEBUG": 4, "TRACE": 5}

NORM = [
    (re.compile(r"[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}"), "<uuid>"),
    (re.compile(r"(?:union:)?/?[A-Za-z]:[\\/][^'\"\s,;)\]]*|(?<![\w.])/(?:[\w.-]+/){2,}[\w.-]*"), "<路径>"),
    (re.compile(r"@[0-9a-f]{5,}\b|\b0x[0-9a-fA-F]+\b|\b(?=[0-9a-f]*\d)[0-9a-f]{8,}\b"), "<hash>"),
    (re.compile(r"-?\d+(?:\.\d+)?(?:E-?\d+)?"), "#"),
    (re.compile(r"#(?:\s*,\s*#)+"), "#,#"),
    (re.compile(r"\[[^\[\]]*, [^\[\]]*\]?"), "[…]"),
]


def norm(text):
    text = text[:1000]
    for pattern, to in NORM:
        text = pattern.sub(to, text)
    return text


def ours(name):
    return name.startswith((LOADER, "com.gaodynasty."))


def parse_stack(lines):
    """[(前缀, 异常类, 消息, [(方法, 位置)])]，按打印顺序。"""
    out = []
    for line in lines:
        f = FRAME.match(line)
        if f:
            if not out:
                out.append(("", "", "", []))
            if len(out[-1][3]) < 400:
                out[-1][3].append(((LOADER if LOADER in (f[1] or "") else "") + f[2], f[3]))
            continue
        t = THROWN.match(line)
        if t and (t[1] or not out or not out[-1][3]) and re.search(r"(Exception|Error|Throwable|Failure)\b|Caused by", line):
            out.append((t[1] or "", t[2], t[3] or "", []))
    return [x for x in out if x[1] or x[3]]


def frames(stack, keep):
    """留最上面两行和自己人的，按原来的顺序。"""
    pick = [f for i, f in enumerate(stack) if i < 2 or ours(f[0])]
    return pick[:keep]


def trim(chain):
    """根因放最前，外面几层各留一行。"""
    if not chain:
        return []
    causes = [x for x in chain if x[0] != "Suppressed"] or chain
    root = causes[-1]
    out = [(root[1] + (": " + root[2] if root[2] else ""))[:400]]
    out += [f"  at {m}({at})" for m, at in frames(root[3], 7)]
    for x in reversed(causes[:-1]):
        out.append(("外层 " + x[1] + (": " + x[2] if x[2] else ""))[:240])
        near = next((f for f in x[3] if ours(f[0])), None)
        if near and f"  at {near[0]}({near[1]})" not in out:
            out.append(f"  at {near[0]}({near[1]})")
        if len(out) > 14:
            break
    return out


def scripts_of(message, chain):
    found = []
    for m in SCRIPT_ID.finditer(message[:1000]):
        found.append((m[1] or m[2]).replace("\\", "/"))
    found += [m[1].rstrip(".") for m in NAMED.finditer(message[:1000])]
    for _, _, _, stack in chain:
        found += [re.sub(r"\$.*", "", f[0][len(LOADER):].rsplit(".", 1)[0]) for f in stack if f[0].startswith(LOADER)]
    out = []
    for f in found:   # local:demo/A 已经在了就不再写 demo/A、demo.A
        if not any(o == f or o.endswith((":" + f, "/" + f)) or o.split(":")[-1].replace("/", ".") == f for o in out):
            out.append(f)
    return out


def records(lines):
    """(级别, 记录器, 时间, 消息, 后面跟着的行)。"""
    cur, crash = None, False
    for line in lines:
        line = line.rstrip("\r\n")
        m = HEAD.match(line) if line.startswith("[") else None
        if m:
            message = m[5]
            if m[4].startswith(("STDERR", "STDOUT")):   # 逐行转进日志的 printStackTrace，去掉 [类:方法:行] 前缀，接到上一条后面
                message = re.sub(r"^\[[\w.$<>]+:[\w$<>]+:-?\d+\]: ", "", message)
                if cur and (FRAME.match(message) or message.startswith("Caused by: ")):
                    cur[4].append(message)
                    continue
            if cur:
                yield cur
            crash = CRASH in message
            cur = ["FATAL" if crash else m[3], m[4].strip("/"), m[1], message, []]
        elif CRASH in line:
            if cur and not crash:
                yield cur
            if not crash:
                cur, crash = ["FATAL", "崩溃报告", "", CRASH, []], True
        elif not crash and line and not line[0].isspace() and THROWN.match(line) and (
                line.startswith("Exception in thread") or not cur or RANK[cur[0]] > 2):
            if cur:   # 没经过日志、直接打到控制台的异常
                yield cur
            cur = ["ERROR", "控制台", cur[2] if cur else "", line, [line]]
        elif cur:
            if len(cur[4]) < 3000:
                cur[4].append(line)
    if cur:
        yield cur


def crash_kind(rec):
    """崩溃报告：时间、描述、第一段异常。"""
    body, when, what = rec[4], rec[2], ""
    for i, line in enumerate(body):
        if line.startswith("Time: "):
            when = line[6:]
        elif line.startswith("Description: "):
            what = line[13:]
        elif line.startswith("A detailed walkthrough") or line.startswith("-- "):
            body = body[:i]
            break
    return when, "崩溃：" + (what or "没有描述"), parse_stack(body)


def similar(a, b):
    same = sum(x == y for x, y in zip(a, b))
    return same >= 0.6 * len(a) and same >= 3


def fold(kinds):
    """没有堆栈、只差一两个名字的（同一个着色器缺十个 uniform）并成一种。"""
    out, buckets = [], {}
    for k in kinds:
        words = k.pop("_norm").split(" ")
        if k["stack"]:
            out.append(k)
            continue
        bucket = buckets.setdefault((k["level"], k["logger"], len(words)), [])
        for other, w, varied in bucket:
            if similar(w, words):
                for i, (x, y) in enumerate(zip(w, words)):
                    if x != y:
                        varied.setdefault(i, {x: 1})[y] = 1
                other["count"] += k["count"]
                other["scripts"] = list(dict.fromkeys(other["scripts"] + k["scripts"]))
                break
        else:
            bucket.append((k, words, {}))
            out.append(k)
    for bucket in buckets.values():
        for k, words, varied in bucket:
            if varied:
                k["varies"] = [list(v) for _, v in sorted(varied.items())]
    return out


def read(path):
    data = Path(path).read_bytes()
    for name in ("utf8", "gb18030"):
        try:
            return data.decode(name).split("\n")
        except UnicodeDecodeError:
            pass
    return data.decode("utf8", "replace").split("\n")


def digest(source, top=20):
    """source：日志路径，或者一行一行的列表。返回能直接转 JSON 的字典。"""
    lines = read(source) if isinstance(source, (str, Path)) else source
    kinds, compile_, totals, seen = {}, {}, {}, 0
    for rec in records(lines):
        level, logger, when, message, body = rec
        seen += 1
        crash = level == "FATAL" and CRASH in message
        framed = crash or any(FRAME.match(x) for x in body[:60])
        if RANK[level] > 2 and not framed:
            continue
        totals[level] = totals.get(level, 0) + 1
        c = COMPILE.match(message)
        if c:
            s = compile_.setdefault(c[1].replace("\\", "/"), {"count": 0, "errors": {}, "first_time": when})
            s["count"] += 1
            s["errors"].setdefault((int(c[2]), c[3]))
            continue
        if crash:
            when, message, chain = crash_kind(rec)
        else:
            chain = parse_stack(body) if framed else []
        short = norm(message)
        key = (level, logger, short)
        if chain:
            causes = [x for x in chain if x[0] != "Suppressed"] or chain
            root = causes[-1]
            key += (root[1], norm(root[2]), next((f for f in root[3] if ours(f[0])), root[3][0] if root[3] else None))
        k = kinds.get(key)
        if k:
            k["count"] += 1
            continue
        extra = [x for x in body[:4] if x.strip()] if not chain else []
        kinds[key] = {"level": level, "logger": logger, "count": 1, "first_time": when, "message": "\n".join([message] + extra)[:1500],
                      "stack": trim(chain), "scripts": scripts_of(message, chain), "_norm": short}
    broken = {re.sub(r"\.java$", "", s) for s in compile_}
    for key, k in list(kinds.items()):
        a = AFTER.match(k["message"])
        if a and a[1].replace(":", "/") in broken:
            del kinds[key]
    found = sorted(fold(list(kinds.values())), key=lambda k: (RANK[k["level"]], -k["count"]))
    scripts = []
    for name, s in compile_.items():
        errors = sorted(s["errors"])
        scripts.append({"script": name, "distinct": len(errors), "count": s["count"], "first_time": s["first_time"],
                        "first": [{"line": n, "message": m} for n, m in errors[:3]]})
    scripts.sort(key=lambda s: -s["distinct"])
    return {"lines": len(lines), "records": seen, "totals": totals, "compile": scripts, "kinds": found[:top], "kinds_total": len(found)}


def show(d):
    t = d["totals"]
    out = [f"{d['lines']} 行，" + ("、".join(f"{k} {t[k]} 条" for k in sorted(t, key=RANK.get)) or "没有警告和报错")
           + (f"，折成 {d['kinds_total']} 种" if d["kinds_total"] else "")]
    for s in d["compile"]:
        a = s["first"][0]
        again = f"（打了 {s['count']} 条）" if s["count"] > s["distinct"] else ""
        out.append(f"编译不过  {s['script']}：{s['distinct']} 处{again}，第一处 line {a['line']}: {a['message']}")
        out += [f"      line {e['line']}: {e['message']}" for e in s["first"][1:]]
    for k in d["kinds"]:
        out.append(f"{k['level']} ×{k['count']}  {k['first_time']}  [{k['logger'].rsplit('.', 1)[-1]}]")
        text = k["message"].split("\n")
        out += ["    " + (x if len(x) <= 300 else x[:300] + "…") for x in text]
        for v in {len(v): v for v in reversed(k.get("varies", []))}.values():   # 几处一起变的只写一处
            out.append(f"    同类 {len(v)} 种：" + "、".join(x.strip(":,;()'")[:60] for x in v[:8]) + (" …" if len(v) > 8 else ""))
        out += ["    " + x for x in k["stack"]]
        if k["scripts"]:
            out.append("    脚本 " + "、".join(k["scripts"][:8]) + (" …" if len(k["scripts"]) > 8 else ""))
    if d["kinds_total"] > len(d["kinds"]):
        out.append(f"还有 {d['kinds_total'] - len(d['kinds'])} 种没列，加 --top")
    return "\n".join(out)


def main():
    sys.stdout.reconfigure(encoding="utf8", errors="replace")
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("log")
    a.add_argument("--json", action="store_true")
    a.add_argument("--top", type=int, default=20)
    o = a.parse_args()
    d = digest(o.log, o.top)
    print(json.dumps(d, ensure_ascii=False, indent=1) if o.json else show(d))


if __name__ == "__main__":
    main()
