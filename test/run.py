#!/usr/bin/env python3
"""跑脚本包里的测试（packs/<包>/tests/）。测试服没开就开，开着就直接用。说明见 docs/AI-TESTING.md。

  python test/run.py                     全部
  python test/run.py CarTest             名字里带 CarTest 的（可以用逗号写几个，可以写到方法、到 [数值]）
  python test/run.py --changed           改过的脚本影响到的，加上上次没过的
  python test/run.py CarTest --view      同时拍照（t.shot / t.film），用不显示窗口的测试客户端跑
  python test/run.py --guest             联机的那些：另开一个真客户端连进测试服（@Test(guests = 1)）
  python test/run.py CarTest --times 10  每条连跑 10 遍
  python test/run.py --list              只列名字
  python test/run.py --stop              关掉测试服和测试客户端

退出码：0 全过，1 有没过的或脚本编译报错，2 测试服本身没起来。"""
import argparse, contextlib, json, os, shutil, subprocess, sys, time, uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WIN = os.name == "nt"


def alive(pid, before=None):
    """before：进程得在这个时间之前启动。编号会被别的程序重新用上。"""
    if WIN:
        import ctypes
        k = ctypes.windll.kernel32
        h = k.OpenProcess(0x1000, False, pid)
        if not h:
            return False
        code = ctypes.c_ulong()
        k.GetExitCodeProcess(h, ctypes.byref(code))
        born, *rest = [ctypes.c_ulonglong() for _ in range(4)]
        k.GetProcessTimes(h, ctypes.byref(born), *map(ctypes.byref, rest))
        k.CloseHandle(h)
        return code.value == 259 and (before is None or born.value / 1e7 - 11644473600 < before)
    try:
        os.kill(pid, 0)
        return True
    except OSError:
        return False


def clear(path):
    """刚退出的进程可能还占着文件，等一会再删。"""
    for left in range(50, -1, -1):
        try:
            shutil.rmtree(path) if path.is_dir() else path.unlink(missing_ok=True)
            return
        except OSError:
            if not left:
                raise
            time.sleep(0.2)


@contextlib.contextmanager
def alone(path):
    """几个人同时跑时，启动和重启一个一个来。"""
    path.parent.mkdir(parents=True, exist_ok=True)
    while True:
        try:
            fd = os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY)
            break
        except OSError:
            try:
                owner = int(path.read_text() or 0)
                if owner and not alive(owner):
                    path.unlink(missing_ok=True)
            except (OSError, ValueError):
                pass
            time.sleep(0.3)
    os.write(fd, str(os.getpid()).encode())
    os.close(fd)
    try:
        yield
    finally:
        path.unlink(missing_ok=True)


def newest(*folders):
    """这些目录里最新的修改时间。"""
    best = 0
    for f in folders:
        for d, _, names in os.walk(ROOT / f):
            for n in names:
                best = max(best, os.stat(os.path.join(d, n)).st_mtime)
    return best


def why(log):
    """控制台日志里第一处崩溃原因，没有就给末尾。"""
    lines = log.read_text("utf8", "replace").splitlines()
    for i, line in enumerate(lines):
        if "---- Minecraft Crash Report" in line or "Exception in thread" in line:
            body = [x for x in lines[i:i + 200] if not x.startswith("//")]
            keep = [k for k, x in enumerate(body) if "Exception" in x or "Error" in x or x.startswith("Caused by")]
            return "\n".join("\n".join(body[k:k + 6]) for k in keep[:3] + keep[3:][-1:])
    return "\n".join(lines[-25:])


class Host:
    def __init__(self, view, packs, guest=False, addon=False):
        self.view, self.packs, self.guest, self.addon = view, packs, guest, addon
        self.name = "testGuest" if guest else "testClient" if view else "testServer"
        self.dir = ROOT / "build" / ("test-guest" if guest else "test-client" if view else "test-server")
        self.lock = self.dir / "start.json"

    def info(self):
        try:
            return json.loads((self.dir / "ready.json").read_text("utf8"))
        except (OSError, ValueError):
            return None

    def running(self):
        i = self.info()
        return i if i and alive(i["pid"], (self.dir / "ready.json").stat().st_mtime) else None

    def stale(self):
        """核心改过、换了包目录：要重启。"""
        try:
            s = json.loads(self.lock.read_text("utf8"))
        except (OSError, ValueError):
            return True
        src = newest("src/main/java", "src/main/resources", *(["creation-expansion/src"] if self.addon else []))
        return s["packs"] != self.packs or s.get("addon", False) != self.addon or max(src, (ROOT / "build.gradle").stat().st_mtime) > s["time"]

    def stop(self):
        i = self.running()
        if not i:
            return False
        if self.guest:
            (self.dir / "quit").touch()
        else:
            self.send({"stop": True})
        for _ in range(100):
            if not self.running():
                break
            time.sleep(0.2)
        else:
            raise SystemExit(f"测试进程 {i['pid']} 没有自己退出")
        return True

    def send(self, request):
        box = self.dir / "requests"
        box.mkdir(parents=True, exist_ok=True)
        rid = time.strftime("%m%d-%H%M%S-") + uuid.uuid4().hex[:4]
        part = box / (rid + ".part")
        part.write_text(json.dumps(request), "utf8")
        part.replace(box / (rid + ".json"))
        return rid

    def build_addon(self, mods):
        """创造附属打成 jar 放进测试客户端。它要先有这一版的本体 jar。"""
        gradle = str(ROOT / ("gradlew.bat" if WIN else "gradlew"))
        for args in (["jar"], ["-p", "creation-expansion", "jar"]):
            r = subprocess.run([gradle, *args, "--offline", "-q"], cwd=ROOT, capture_output=True, text=True, encoding="utf8", errors="replace")
            if r.returncode:
                print((r.stdout + r.stderr)[-4000:])
                raise SystemExit(2)
        mods.mkdir(parents=True, exist_ok=True)
        jars = (ROOT / "creation-expansion/build/libs").glob("lordera-creation-*.jar")
        shutil.copy(max(jars, key=lambda f: f.stat().st_mtime), mods)

    def start(self):
        print("启动连进来的客户端……" if self.guest else "启动测试客户端……" if self.view else "启动测试服……", file=sys.stderr, flush=True)
        began = time.time()
        for old in ("requests", "quit", "ready.json", "run/saves", "run/world", "run/logs"):   # 都是上次测试进程自己留下的
            clear(self.dir / old)
        (self.dir / "run" / "config").mkdir(parents=True, exist_ok=True)
        if self.view or self.guest:
            (self.dir / "run" / "options.txt").write_text(
                "version:3955\npauseOnLostFocus:false\nonboardAccessibility:false\ntutorialStep:none\nsoundCategory_master:0.0\n"
                "renderDistance:8\nsimulationDistance:6\nmaxFps:30\nenableVsync:false\nskipMultiplayerWarning:true\nbobView:false\n", "utf8")
            (self.dir / "run" / "config" / "fml.toml").write_text("earlyWindowControl = false\n", "utf8")
        slots = ROOT / "build/test-server/run/config/gdynworld-slots.json"
        if self.guest and slots.exists():   # 空位数和测试服一样才连得上
            shutil.copy(slots, self.dir / "run" / "config")
        mods = self.dir / "run" / "mods"
        for old in mods.glob("lordera-creation-*.jar"):
            old.unlink()
        if self.addon:
            self.build_addon(mods)
        task = self.name[0].upper() + self.name[1:]
        gradle = [str(ROOT / ("gradlew.bat" if WIN else "gradlew")), "classes", f"create{task}LaunchScript", f"prepare{task}Run",
                  "--offline", "-q", f"-PtestPacks={self.packs}"]
        r = subprocess.run(gradle, cwd=ROOT, capture_output=True, text=True, encoding="utf8", errors="replace")
        if r.returncode:
            print((r.stdout + r.stderr)[-4000:])
            raise SystemExit(2)
        script = ROOT / "build" / "moddev" / ("run" + task + (".cmd" if WIN else ".sh"))
        self.lock.write_text(json.dumps({"time": began, "packs": self.packs, "addon": self.addon}), "utf8")
        log = open(self.dir / "console.log", "w", encoding="utf8")
        env = {k: v for k, v in os.environ.items() if k != "JAVA_TOOL_OPTIONS"}
        extra = {"creationflags": 0x08000000 | 0x00000200} if WIN else {"start_new_session": True}   # 没有窗口，不跟着这个终端关
        p = subprocess.Popen(["cmd", "/c", str(script)] if WIN else ["sh", str(script)], cwd=self.dir / "run", stdin=subprocess.DEVNULL,
                             stdout=log, stderr=subprocess.STDOUT, env=env, **extra)
        while not self.running():
            if p.poll() is not None or time.time() - began > 300:
                print(why(self.dir / "console.log"))
                raise SystemExit(2)
            time.sleep(0.3)
        print(f"  {time.time() - began:.0f} 秒", file=sys.stderr, flush=True)

    def ask(self, request, limit):
        rid = self.send(request)
        out = self.dir / "results" / rid / "result.json"
        began = time.time()
        while not out.exists():
            if not self.running():
                print("测试进程中途退出了：\n" + why(self.dir / "console.log"))
                raise SystemExit(2)
            if time.time() - began > limit:
                print(f"{limit} 秒还没跑完，日志在 {self.dir / 'console.log'}")
                raise SystemExit(2)
            time.sleep(0.05)
        old = sorted((self.dir / "results").iterdir())[:-30]
        for d in old:
            shutil.rmtree(d, ignore_errors=True)
        return json.loads(out.read_text("utf8"))


def show(result, verbose):
    for e in result["compile"]:
        print("脚本报错  " + e)
    if "names" in result:
        print("\n".join(result["names"]))
        return not result["compile"]
    tests = result["tests"]
    bad = [t for t in tests if not t["ok"]]
    for t in tests:
        if t["ok"] and not (t["notes"] or t["shots"] or verbose):
            continue
        print(f"{'通过' if t['ok'] else '没过'}  {t['name']}  {t['ticks']} 刻" + ("" if t["ok"] else "  " + t["reason"]))
        if verbose or not t["ok"]:
            for c in t["checks"]:
                print(f"    {'✓' if c['ok'] else '✗'} {c['name']} = {c['value']}  （要 {c['wanted']}）")
        for k, v in t["notes"].items():
            print(f"    {k} = {v}")
        for p in t.get("peaks", []):
            print("    " + p)
        for e in t["errors"][:3]:
            print("    日志 " + e)
        for s in t["shots"]:
            print(f"    图 {t['dir']}/{s}")
        if not t["ok"]:
            print("    详情 " + t["dir"])
    print(f"{len(tests) - len(bad)}/{len(tests)} 过，{result['ms'] / 1000:.1f} 秒" if tests else "没有匹配的测试")
    return not bad and not result["compile"]


def main():
    for s in (sys.stdout, sys.stderr):
        s.reconfigure(encoding="utf8", errors="replace")
    a = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    a.add_argument("filter", nargs="*")
    a.add_argument("--changed", action="store_true")
    a.add_argument("--view", action="store_true")
    a.add_argument("--guest", action="store_true")
    a.add_argument("--addon", action="store_true", help="测试客户端里装上创造附属，要和 --view 一起用")
    a.add_argument("--times", type=int, default=0)
    a.add_argument("--list", action="store_true")
    a.add_argument("--stop", action="store_true")
    a.add_argument("--restart", action="store_true")
    a.add_argument("--json", action="store_true", help="原样打印结果")
    a.add_argument("-v", "--verbose", action="store_true", help="通过的也列出每一项")
    a.add_argument("--packs", default="run/gdynworld/packs", help="脚本包目录")
    a.add_argument("--limit", type=int, default=600, help="最多等多少秒")
    o = a.parse_args()
    packs = str((ROOT / o.packs).resolve())
    if o.stop:
        for h, name in ((Host(False, packs), "测试服"), (Host(True, packs), "测试客户端"), (Host(False, packs, True), "连进来的客户端")):
            if h.stop():
                print("已关掉" + name)
        return 0
    h = Host(o.view, packs, addon=o.addon and o.view)
    need = [h] + ([Host(False, packs, True)] if o.guest else [])
    for x in need + ([] if o.guest else [Host(False, packs, True)]):   # 都先关掉再编译，不然它们占着游戏的 jar
        with alone(x.dir / "start.lock"):
            if x.running() and (o.restart or x.stale()):
                x.stop()
    for x in need:
        with alone(x.dir / "start.lock"):
            if not x.running():
                x.start()
    result = h.ask({"filter": ",".join(o.filter), "changed": o.changed, "times": o.times, "view": o.view, "list": o.list, "guest": o.guest}, o.limit)
    if o.json:
        print(json.dumps(result, ensure_ascii=False))
        return 0 if not result["compile"] and all(t["ok"] for t in result.get("tests", [])) else 1
    return 0 if show(result, o.verbose) else 1


if __name__ == "__main__":
    sys.exit(main())
