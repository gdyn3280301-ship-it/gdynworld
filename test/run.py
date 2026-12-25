#!/usr/bin/env python3
"""跑脚本包里的测试（packs/<包>/tests/）。测试服没开就开，开着就直接用。说明见 docs/AI-TESTING.md。

  python test/run.py                     全部
  python test/run.py CarTest             名字里带 CarTest 的（可以用逗号写几个，可以写到方法、到 [数值]）
  python test/run.py --changed           改过的脚本影响到的，加上上次没过的
  python test/run.py CarTest --view      同时拍照（t.shot / t.film），用不显示窗口的测试客户端跑
  python test/run.py --guest             联机的那些：另开一个真客户端连进测试服（@Test(guests = 1)）
  python test/run.py CarTest --times 10  每条连跑 10 遍
  python test/run.py BenchTest --bench   跑分，和存下的基准比（--save 存成基准，--view 才有每帧和显卡）
  python test/run.py CarTest --profile   每条测试出一份火焰图 flame.html 和最费时的方法
  python test/run.py SettingsTest --view --approve   看过没问题，把这次的截图存成基准，以后变了会报
  python test/run.py --check A.java B.java   只查脚本能不能加载，不重载，报到行号
  python test/run.py --api Bodies.create 查公开接口（类、方法、行号），不用开游戏
  python test/run.py --log 日志文件      把日志折成「哪种错 × 几次 + 第一处」，不写文件就是最近一次测试的
  python test/run.py --list              只列名字
  python test/run.py --status            每个测试槽在干什么
  python test/run.py --stop              关掉闲着的测试进程（--force 连别人正在用的也关，--slot 只关一个）

几个人（几个 AI）可以同时跑：每人自动领一个槽，都占满就排队；编译一个一个来，编好的直接用；跑分时独占整台机器。
别人正在改核心时设 LORDERA_NO_COMPILE=1：不编译，用上次编好的那份。
槽在 build/test-slots/，各有各的世界、日志，还有自己的一份核心，所以别人重新编译不影响正在跑的。
最多开几个看内存，也可以用环境变量 LORDERA_MAX_CLIENTS、LORDERA_MAX_SERVERS 定；--slot 或 LORDERA_SLOT 指定用哪个槽。

退出码：0 全过，1 有没过的或脚本编译报错，2 测试服本身没起来。"""
import argparse, contextlib, json, os, re, shutil, subprocess, sys, time, uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.dont_write_bytecode = True
sys.path.insert(0, str(ROOT / "test" / "tools"))
WIN = os.name == "nt"
SLOTS = ROOT / "build" / "test-slots"
CORE = ("src/main/java", "src/main/resources")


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
        clear(path)   # 别人可能正在读里面的进程号


PERF = SLOTS / "perf"


@contextlib.contextmanager
def machine(whole):
    """跑分要独占整台机器，别的可以一起跑。"""
    PERF.mkdir(parents=True, exist_ok=True)
    mine = PERF / f"{os.getpid()}.shared"

    def others():
        out = []
        for f in PERF.glob("*.shared"):
            if alive(int(f.stem)):
                out.append(f.stem)
            else:
                f.unlink(missing_ok=True)
        return out

    if whole:
        with alone(PERF / "whole.lock"):
            if others():
                print(f"跑分要独占，等 {len(others())} 个正在跑的……", file=sys.stderr, flush=True)
            while others():
                time.sleep(0.5)
            yield
        return
    with alone(PERF / "whole.lock"):
        mine.touch()
    try:
        yield
    finally:
        mine.unlink(missing_ok=True)


def gradle(*args):
    r = subprocess.run([str(ROOT / ("gradlew.bat" if WIN else "gradlew")), *args, "--offline", "-q"],
                       cwd=ROOT, capture_output=True, text=True, encoding="utf8", errors="replace")
    if r.returncode:
        print((r.stdout + r.stderr)[-4000:])
        raise SystemExit(2)


def compiled(addon):
    """把核心（和创造附属）编到最新，别人刚编好的就不再编。要拿着编译锁调。"""
    stamp = ROOT / "build" / "compile.json"
    try:
        done = json.loads(stamp.read_text("utf8"))
    except (OSError, ValueError):
        done = {}
    if os.environ.get("LORDERA_NO_COMPILE") and done.get("core") and (not addon or done.get("addon")):
        return done["core"]   # 别人正在改核心，用上次编好的
    scripts = [ROOT / "build/moddev" / f"run{t}{'.cmd' if WIN else '.sh'}" for t in ("TestServer", "TestClient", "TestGuest")]
    setup = max(f.stat().st_mtime for f in (ROOT / "build.gradle", ROOT / "gradle.properties", ROOT / "src/main/resources/META-INF/accesstransformer.cfg") if f.exists())
    if setup > done.get("setup", 0) or not all(f.exists() for f in scripts):
        for h in everyone():   # 改了这些，游戏本身的 jar 要重做，开着的会占住它
            if h.busy() == os.getpid():
                continue
            told = False
            while h.running() and h.busy():
                if not told:
                    print(f"构建配置变了，等 {h.name} 跑完……", file=sys.stderr, flush=True)
                told = True
                time.sleep(0.5)
            h.stop()
        began = time.time()
        gradle("classes", *(f"{a}{t}{b}" for t in ("TestServer", "TestClient", "TestGuest") for a, b in (("create", "LaunchScript"), ("prepare", "Run"))))
        done.update(setup=began, core=began)
    elif newest(*CORE) > done.get("core", 0):
        began = time.time()
        gradle("classes")
        done["core"] = began
    if addon and max(done["core"], newest("creation-expansion/src")) > done.get("addon", 0):
        began = time.time()
        gradle("jar")
        gradle("-p", "creation-expansion", "jar")
        done["addon"] = began
    stamp.write_text(json.dumps(done), "utf8")
    return done["core"]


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
    """一个测试槽：自己的目录，最多一个测试进程。"""

    def __init__(self, name):
        self.name = name
        self.guest = name == "test-guest"
        self.view = name.startswith("client")
        self.addon = "addon" in name
        self.packs = None
        self.task = "TestGuest" if self.guest else "TestClient" if self.view else "TestServer"
        self.dir = SLOTS / name
        self.lock = self.dir / "start.json"
        self.held = self.dir / "busy.lock"

    def busy(self):
        try:
            pid = int(self.held.read_text())
        except (OSError, ValueError):
            return 0
        return pid if alive(pid, self.held.stat().st_mtime + 1) else 0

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
        src = newest(*CORE, *(["creation-expansion/src"] if self.addon else []))
        return s["packs"] != self.packs or max(src, (ROOT / "build.gradle").stat().st_mtime) > s["time"]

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

    def script(self):
        """这个槽自己的启动脚本和核心：照 Gradle 生成的抄一份，把路径换过来。"""
        made = ROOT / "build" / "moddev"
        kind = self.task[0].lower() + self.task[1:]
        old = ROOT / "build" / {"TestGuest": "test-guest", "TestClient": "test-client", "TestServer": "test-server"}[self.task]
        game = self.dir / "game"
        clear(game)
        shutil.copytree(ROOT / "build/classes/java/main", game / "classes")
        shutil.copytree(ROOT / "build/resources/main", game / "resources")
        swap = [(ROOT / "build/classes/java/main", game / "classes"), (ROOT / "build/resources/main", game / "resources"), (old, self.dir)]
        launch = self.dir / "launch"
        launch.mkdir(exist_ok=True)
        files = [made / f"{kind}{x}" for x in ("RunClasspath.txt", "RunVmArgs.txt", "RunProgramArgs.txt", "LegacyClasspath.txt", "Log4j2.xml")]
        swap += [(f, launch / f.name) for f in files]
        main = made / f"run{self.task}{'.cmd' if WIN else '.sh'}"
        for f in files + [main]:
            text = f.read_text("utf8")
            for a, b in swap:
                for x, y in ((str(a), str(b)), (str(a).replace("\\", "\\\\"), str(b).replace("\\", "\\\\"))):
                    text = re.sub(re.escape(x) + r"(?![\w-])", lambda _: y, text)
            if f.name.endswith("VmArgs.txt"):
                text = re.sub(r'-Dlordera\.packs=[^"\r\n]*', lambda _: "-Dlordera.packs=" + self.packs.replace("\\", "\\\\"), text)
            (launch / f.name).write_text(text, "utf8", newline="")
        return launch / main.name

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
        slots = SLOTS / "server-guest/run/config/gdynworld-slots.json"
        if self.guest and slots.exists():   # 空位数和测试服一样才连得上
            shutil.copy(slots, self.dir / "run" / "config")
        mods = self.dir / "run" / "mods"
        for old in mods.glob("lordera-creation-*.jar"):
            old.unlink()
        with alone(SLOTS / "compile.lock"):
            core = compiled(self.addon)
            if self.addon:
                mods.mkdir(parents=True, exist_ok=True)
                jars = (ROOT / "creation-expansion/build/libs").glob("lordera-creation-*.jar")
                shutil.copy(max(jars, key=lambda f: f.stat().st_mtime), mods)
            script = self.script()
        self.lock.write_text(json.dumps({"time": core, "packs": self.packs}), "utf8")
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


def everyone():
    return [Host(d.name) for d in sorted(SLOTS.iterdir()) if (d / "run").is_dir()] if SLOTS.is_dir() else []


def most(kind):
    """这台机器同时开得了几个。一个客户端要 3 GB 多，测试服 2 GB。"""
    set_by = os.environ.get("LORDERA_MAX_" + kind.upper() + "S", "")
    if set_by.isdigit() and int(set_by) > 0:
        return int(set_by)
    gb = 16
    if WIN:
        import ctypes
        kb = ctypes.c_ulonglong()
        if ctypes.windll.kernel32.GetPhysicallyInstalledSystemMemory(ctypes.byref(kb)):
            gb = kb.value / 1048576
    elif hasattr(os, "sysconf"):
        gb = os.sysconf("SC_PAGE_SIZE") * os.sysconf("SC_PHYS_PAGES") / 2 ** 30
    return (1 if gb < 24 else 2) if kind == "client" else (2 if gb < 24 else 4)


@contextlib.contextmanager
def slot(view, packs, addon, guest, want):
    """领一个槽，用完放回去。先找开着、配置一样、不用重启的。"""
    kind = "client" if view else "server"
    if want:
        if not re.fullmatch(r"(client|client-addon|server)-[\w-]+", want) or want.startswith("client") != view or ("addon" in want) != addon or want == "server-guest":
            raise SystemExit(f"槽名 {want} 不对：客户端写 client-…，带创造附属写 client-addon-…，测试服写 server-…")
        names = [want]
    elif guest:
        names = ["server-guest"]
    else:
        names = [f"{kind}{'-addon' if addon else ''}-{i + 1}" for i in range(most(kind))]
    told = False
    while True:
        with alone(SLOTS / "pick.lock"):
            free = [h for h in map(Host, names) if not h.busy()]
            for h in free:
                h.packs = packs
            free.sort(key=lambda h: (0 if h.running() and not h.stale() else 1 if h.running() else 2, h.name))
            # 带附属和不带的客户端合起来算数量：别的种类闲着就关掉让位
            up = [h for h in everyone() if h.view == view and not h.guest and h.running()]
            for h in free:
                if not want and not h.running() and len(up) >= most(kind):
                    idle = [x for x in up if not x.busy()]
                    if not idle:
                        continue
                    idle[0].stop()
                h.dir.mkdir(parents=True, exist_ok=True)
                h.held.write_text(str(os.getpid()))
                break
            else:
                h = None
        if h:
            break
        if not told:
            print("测试槽都有人在用，排队……", file=sys.stderr, flush=True)
            told = True
        time.sleep(0.5)
    try:
        yield h
    finally:
        h.held.unlink(missing_ok=True)


def hot(t):
    """采样结果里最值得看的几行，全部的在 profile.json。"""
    p = t["profile"]
    print(f"    火焰图 {t['dir']}/flame.html")
    for k, name in (("render", "渲染"), ("server", "服务端"), ("workers", "后台")):
        if k in p:
            line = lambda rows, n: "，".join(f"{r['name'].lstrip('~')} {r['percent']:.0f}%" for r in rows[:n])
            print(f"    {name}  忙 {p[k]['busyPercent']:.0f}%  模块 {line(p[k]['parts'], 4)}")
            if p[k]["scripts"]:
                print(f"      脚本 {line(p[k]['scripts'], 4)}")
            for r in p[k]["self"][:4]:
                print(f"      {r['percent']:5.1f}%  {r['name'].lstrip('~')}")
    for s in p["spikes"][:3]:
        print(f"    卡了一下 {'一帧' if s['kind'] == 'frame' else '一刻'} {s['ms']:.0f} 毫秒" + (f"，其中垃圾回收 {s['gcMs']}" if s["gcMs"] else "") + (f"  {s['path'][-1].lstrip('~')}" if s["path"] else ""))


def show(result, verbose):
    for e in result["compile"]:
        print("脚本报错  " + e)
    if "names" in result:
        print("\n".join(result["names"]))
        return not result["compile"]
    tests = result["tests"]
    bad = [t for t in tests if not t["ok"]]
    for t in tests:
        if t["ok"] and not (t["notes"] or t["shots"] or verbose or "profile" in t):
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
        if "profile" in t:
            hot(t)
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
    a.add_argument("--bench", action="store_true", help="跑分")
    a.add_argument("--save", nargs="?", const="base", metavar="名字", help="把这次跑分存成基准，不写名字就是 base")
    a.add_argument("--against", default="base", metavar="名字", help="和哪个基准比")
    a.add_argument("--profile", action="store_true", help="采样，出火焰图")
    a.add_argument("--approve", action="store_true", help="把这次的截图存成基准")
    a.add_argument("--check", nargs="+", metavar="文件", help="只查这些脚本能不能加载")
    a.add_argument("--api", metavar="名字", help="查公开接口")
    a.add_argument("--log", nargs="?", const="", metavar="文件", help="折叠一份日志")
    a.add_argument("--list", action="store_true")
    a.add_argument("--stop", action="store_true")
    a.add_argument("--force", action="store_true", help="和 --stop 一起用：正在跑的也关")
    a.add_argument("--compile", action="store_true", help="只编译核心，几个人同时编时排队")
    a.add_argument("--status", action="store_true", help="每个测试槽在干什么")
    a.add_argument("--slot", default=os.environ.get("LORDERA_SLOT", ""), metavar="名字", help="用这个槽，比如 client-2")
    a.add_argument("--close", action="store_true", help="跑完把自己用的测试进程关掉")
    a.add_argument("--restart", action="store_true")
    a.add_argument("--json", action="store_true", help="原样打印结果")
    a.add_argument("-v", "--verbose", action="store_true", help="通过的也列出每一项")
    a.add_argument("--packs", default="run/gdynworld/packs", help="脚本包目录")
    a.add_argument("--limit", type=int, default=1500, help="最多等多少秒")
    o = a.parse_args()
    if o.api:
        import api_index
        print(api_index.find(o.api))
        return 0
    if o.log is not None:
        import digest
        logs = [Path(o.log)] if o.log else [f for f in SLOTS.glob("*/console.log")]
        if not logs or not logs[0].exists():
            print("没有这份日志")
            return 2
        print(digest.show(digest.digest(max(logs, key=lambda f: f.stat().st_mtime))))
        return 0
    packs = str((ROOT / o.packs).resolve())
    if o.compile:
        with alone(SLOTS / "compile.lock"):
            compiled(o.addon)
        print("编译通过")
        return
    if o.status:
        for h in everyone():
            i, who = h.running(), h.busy()
            print(f"{h.name:16} " + ("没开" if not i else f"开着，进程 {i['pid']}") + (f"，{who} 在用" if who else ""))
        return 0
    if o.stop:
        for h in everyone():
            if o.slot and h.name != o.slot:
                continue
            if h.busy() and not o.force:
                print(f"{h.name} 有人在用，没关（要关加 --force）")
            elif h.stop():
                print("已关掉 " + h.name)
        return 0
    if o.view and not (o.filter or o.changed or o.list or o.check):
        print("开画面是一条条按正常游戏速度跑的，全跑要十几二十分钟。写上要看的名字，或者用 --changed；全套去掉 --view 跑，七八分钟。")
        return 2
    whole = o.bench or o.profile
    with machine(whole), slot(o.view, packs, o.addon and o.view, o.guest, o.slot) as h:
        need = [h]
        if o.guest:
            need.append(Host("test-guest"))
            need[1].packs = packs
        if whole:
            for x in everyone():   # 闲着的也在走刻、画画面，会影响数字
                if x.name not in [n.name for n in need]:
                    x.stop()
        try:
            for x in need:
                if x.running() and (o.restart or x.stale()):
                    x.stop()
                if not x.running():
                    x.start()
            return work(o, h, packs)
        finally:
            if o.close:
                for x in need:
                    x.stop()


def work(o, h, packs):
    if o.check:
        files = []
        for f in o.check:
            p = Path(f).resolve()
            files.append(p.relative_to(packs).as_posix() if p.is_relative_to(packs) else f.replace("\\", "/"))
        r = h.ask({"check": files}, 60)
        if "error" in r:
            print(r["error"])
            return 2
        for d in r["diagnostics"] + r["affected"] + r["warnings"]:
            print("  " + (d if isinstance(d, str) else "%s:%s:%s  %s" % (d["path"], d["line"], d["column"], d["message"]) if "line" in d else json.dumps(d, ensure_ascii=False)))
        print(("能加载" if r["ok"] else "加载不了") + f"，{r['ms']} 毫秒")
        return 0 if r["ok"] else 1
    result = h.ask({"filter": ",".join(o.filter), "changed": o.changed, "times": o.times, "view": o.view, "list": o.list, "guest": o.guest, "bench": o.bench, "profile": o.profile}, o.limit)
    if o.json:
        print(json.dumps(result, ensure_ascii=False))
        return 0 if not result["compile"] and all(t["ok"] for t in result.get("tests", [])) else 1
    fine = show(result, o.verbose)
    if o.view and not o.bench and any(t["shots"] for t in result.get("tests", [])):
        import shots
        if o.approve and fine:
            print(f"已存成基准图 {shots.approve(result, ROOT)} 张")
        rows = [r for r in shots.compare(result, ROOT) if r["state"] not in ("same", "none")]
        if rows:
            print(shots.show(rows))
            fine = fine and not any(r["bad"] for r in rows)
    if o.bench and result.get("tests"):
        import bench
        run = bench.collect(result, o.view)
        print(bench.show(run, bench.load(o.against), o.against))
        bench.save(run, "last")
        if o.save and fine:
            bench.save(run, o.save)
            print(f"已存成基准「{o.save}」")
    return 0 if fine else 1


if __name__ == "__main__":
    sys.exit(main())
