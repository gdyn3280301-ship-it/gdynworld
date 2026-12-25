"""跑分结果：存成基准、和基准比、列成表。test/run.py --bench 用。"""
import json, subprocess, time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
STORE = ROOT / "build" / "bench"


def plugged():
    """插着电没有；不知道是 None。没插电时电脑会降频，两边不能比。"""
    try:
        import ctypes
        s = (ctypes.c_ubyte * 12)()
        return None if not ctypes.windll.kernel32.GetSystemPowerStatus(ctypes.byref(s)) or s[0] > 1 else s[0] == 1
    except (AttributeError, OSError):
        return None


def collect(result, view):
    """同一条连跑几遍（--times）的合在一起。"""
    tests = {}
    for t in result["tests"]:
        for name, b in t.get("bench", {}).items():
            tests.setdefault(t["name"].split("#")[0] + " · " + name, []).append(b)
    head = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=ROOT, capture_output=True, text=True).stdout.strip()
    return {"time": time.strftime("%Y-%m-%d %H:%M"), "commit": head, "plugged": plugged(), "view": view, "tests": tests}


def save(run, name):
    STORE.mkdir(parents=True, exist_ok=True)
    (STORE / f"{name}.json").write_text(json.dumps(run, ensure_ascii=False, indent=1), "utf8")


def load(name):
    f = STORE / f"{name}.json"
    return json.loads(f.read_text("utf8")) if f.exists() else None


def middle(v):
    v = sorted(v)
    return v[len(v) // 2] if len(v) % 2 else (v[len(v) // 2 - 1] + v[len(v) // 2]) / 2


def metrics(runs):
    """{名字: (值, 自己的波动百分比)}。跑了几遍取中间的，波动按各段、各遍里最散的算。"""
    seen = {}
    for b in runs:
        rows = {}
        if b.get("frame", {}).get("count"):
            rows["每帧 中位"] = (b["frame"]["p50"], b["rounds"])
            rows["每帧 最慢1%"] = (b["frame"]["slowest1"], None)
            rows["渲染线程 中位"] = (b["cpu"]["p50"], None)
        for k, v in b.get("gpu", {}).items():
            if v.get("count"):
                rows["显卡 " + ("整个世界" if k == "stage:world" else k)] = (v["p50"], None)
        if b.get("tick", {}).get("count"):
            rows["每刻 中位"] = (b["tick"]["p50"], b["tickRounds"])
            rows["每刻 P99"] = (b["tick"]["p99"], None)
        for k, v in rows.items():
            seen.setdefault(k, []).append(v)
    out = {}
    for k, v in seen.items():
        value = middle([x for x, _ in v])
        spread = [100 * (max(r) - min(r)) / 2 / max(middle(r), 1e-6) for _, r in v if r]
        if len(v) > 1:
            spread.append(100 * (max(x for x, _ in v) - min(x for x, _ in v)) / 2 / max(value, 1e-6))
        out[k] = (value, max(spread, default=None))
    return out


def verdict(name, a, b):
    """差多少才算数：比两边自己的波动大，也比 3% 大。最慢的那几帧同样的代码两次也能差一半，只列出来，不判。"""
    (x, dx), (y, dy) = a, b
    change = 100 * (y - x) / max(x, 1e-6)
    if "最慢" in name or "P99" in name:
        return change, None, "只供参考"
    need = max(3 if dx is not None and dy is not None else 6, dx or 0, dy or 0)
    word = "看不出差别" if abs(change) <= need or abs(y - x) < 0.03 else "变慢" if change > 0 else "变快"
    return change, need, word


def table(rows):
    wide = lambda s: sum(2 if ord(c) > 0x2E80 else 1 for c in s)
    w = [max(wide(r[i]) for r in rows) for i in range(len(rows[0]))]
    return "\n".join("    " + "  ".join(c + " " * (w[i] - wide(c)) if i in (0, len(r) - 1) else " " * (w[i] - wide(c)) + c for i, c in enumerate(r)).rstrip() for r in rows)


def pair(old, new, heads):
    rows = [["", *heads, "变化", "要差过", ""]]
    for k in new:
        if k not in old:
            continue
        change, need, word = verdict(k, old[k], new[k])
        rows.append([k, f"{old[k][0]:.2f}", f"{new[k][0]:.2f}", f"{change:+.0f}%", "" if need is None else f"{need:.0f}%", word])
    # 显卡小步只留耗时大的
    small = sorted((r for r in rows[1:] if r[0].startswith("显卡") and "整个世界" not in r[0]), key=lambda r: -max(float(r[1]), float(r[2])))[8:]
    return table([r for r in rows if r not in small])


def show(run, base, name):
    """返回整张对比，毫秒。"""
    out = []
    if run["plugged"] is False:
        out.append("没插电：电脑会降频，这次的数只能和同样没插电的比。")
    usable = base is not None and base["plugged"] == run["plugged"] and base["view"] == run["view"]
    if base is None:
        out.append(f"还没有基准「{name}」。加 --save 把这次存成基准。")
    elif not usable:
        out.append(f"基准「{name}」" + ("插着电" if base["plugged"] else "没插电") + ("、有画面" if base["view"] else "、没画面") + "，和这次条件不同，不比。")
    else:
        out.append(f"和基准「{name}」比（{base['time']}，{base['commit']}），单位毫秒：")
    for test, runs in run["tests"].items():
        out.append(f"  {test}")
        if "off" in runs[0]:
            out.append(pair(metrics([r["off"] for r in runs]), metrics([r["on"] for r in runs]), ["关", "开"]))
            continue
        new = metrics(runs)
        if usable and test in base["tests"]:
            out.append(pair(metrics(base["tests"][test]), new, ["原来", "现在"]))
        else:
            out.append(table([["", "毫秒", "波动"]] + [[k, f"{v:.2f}", "" if d is None else f"±{d:.0f}%"] for k, (v, d) in new.items()]))
    return "\n".join(out)
