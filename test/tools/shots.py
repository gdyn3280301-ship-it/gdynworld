#!/usr/bin/env python3
"""测试拍的图和基准图（test/golden/）比。test/run.py 用 compare、show、approve，也能对着一次的结果单独跑：

  python test/tools/shots.py build/test-slots/client-1/results/<一次>            比较
  python test/tools/shots.py build/test-slots/client-1/results/<一次> --approve  把这次的图定成基准

界面（ui 目录下的测试）逐像素比，别的画面按 16×16 的格子比平均颜色，云、水、粒子动一点不算。
要改某条测试用哪种，写 test/golden/modes.json：{"local/space/LayerHandTest": "ui"}，键是测试名的开头。"""
import json, re, shutil, subprocess, sys, tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from api_index import tool

STATES = {"different": "和基准图不一样", "blank": "画面坏了", "none": "没有基准图", "error": "没比成", "same": "一样"}


def pairs(result, root):
    """[(测试名, 新图, 基准图)]。--times 连跑的几遍（#1、#2）用同一张基准。"""
    out = []
    for t in result.get("tests", []):
        name = re.sub(r"#\d+$", "", t["name"])
        for shot in t["shots"]:
            now = Path(root) / t["dir"] / shot
            if now.exists():
                out.append((t["name"], now, Path(root) / "test/golden" / name / shot))
    return out


def mode(name, modes):
    best = max((k for k in modes if name.startswith(k)), key=len, default=None)
    return modes[best] if best else "ui" if re.search(r"(^|/)\w*ui/", name.lower()) else "scene"


def compare(result, root):
    """每张图一条：test、shot（路径）、mode、state（same / different / blank / none / error）、bad、text、boxes [[x, y, 宽, 高]]、diff（差异图路径或 None）。"""
    root = Path(root)
    every = pairs(result, root)
    if not every:
        return []
    f = root / "test/golden/modes.json"
    modes = json.loads(f.read_text("utf8")) if f.exists() else {}
    jobs = [(mode(name, modes), now, golden if golden.exists() else "-", now.with_name(now.stem + ".diff.png")) for name, now, golden in every]
    with tempfile.TemporaryDirectory() as tmp:
        ask, answer = Path(tmp) / "jobs.txt", Path(tmp) / "out.txt"
        ask.write_text("\n".join("\t".join(map(str, j)) for j in jobs), "utf8")
        p = subprocess.run([tool("java"), "-Xmx1g", "-XX:TieredStopAtLevel=1", "--source", "21", str(Path(__file__).with_name("ShotDiff.java")), str(ask), str(answer)],
                           capture_output=True, text=True, encoding="utf8", errors="replace")
        if p.returncode:
            raise RuntimeError("比图没跑起来：" + p.stderr[-800:])
        lines = answer.read_text("utf8").splitlines()
    out = []
    for (name, now, _), job, line in zip(every, jobs, lines):
        state, text, boxes = line.split("\t")
        out.append({"test": name, "shot": now.as_posix(), "mode": job[0], "state": state, "bad": state not in ("same", "none"), "text": text,
                    "boxes": [[int(n) for n in b.split(",")] for b in boxes.split()], "diff": job[3].as_posix() if job[3].exists() else None})
    return out


def show(rows):
    """一样的不列，没有基准图的只写张数。"""
    out = []
    for r in rows:
        if r["bad"]:
            out.append(f"{STATES[r['state']]}  {r['test']}  {Path(r['shot']).name}  {r['text']}")
            out.append("    图 " + (r["diff"] or r["shot"]))
    none = sum(r["state"] == "none" for r in rows)
    same = sum(r["state"] == "same" for r in rows)
    return "\n".join(out + ["图：" + "，".join(x for x in (f"{same} 张和基准一样" if same else "", f"{sum(r['bad'] for r in rows)} 张有问题" if out else "",
                                                          f"{none} 张没有基准图" if none else "") if x)] if rows else out)


def approve(result, root):
    """把这次拍的图定成基准，返回张数。"""
    every = pairs(result, root)
    for _, now, golden in every:
        golden.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(now, golden)
    return len(every)


def main():
    sys.stdout.reconfigure(encoding="utf8", errors="replace")
    if len(sys.argv) < 2 or sys.argv[2:] not in ([], ["--approve"]):
        raise SystemExit(__doc__)
    root = Path(__file__).resolve().parent.parent.parent
    result = json.loads((Path(sys.argv[1]) / "result.json").read_text("utf8"))
    if sys.argv[2:]:
        print(f"{approve(result, root)} 张定成基准了")
        return 0
    rows = compare(result, root)
    print(show(rows) or "这次没有拍图")
    return 1 if any(r["bad"] for r in rows) else 0


if __name__ == "__main__":
    sys.exit(main())
