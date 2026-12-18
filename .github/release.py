"""Validate the release tag and stage exactly the three supported downloads."""
import hashlib
import os
from pathlib import Path
import re
import shutil
import sys
import tomllib
from zipfile import ZipFile


def require(ok, message):
    if not ok:
        raise SystemExit(message)


core = Path("gradle.properties").read_text(encoding="utf-8")
addon = Path("creation-expansion/build.gradle").read_text(encoding="utf-8")
version = re.search(r"^mod_version=(\S+)$", core, re.M)[1]
require(re.fullmatch(r"\d+\.\d+\.\d+(?:\.\d+)?", version), "Expected a stable version")
require(re.search(r"^version = '([^']+)'$", addon, re.M)[1] == version, "Creation version differs")
ref = os.environ.get("GITHUB_REF", "")
if ref.startswith("refs/tags/"):
    require(ref == f"refs/tags/v{version}", f"Expected tag v{version}, received {ref}")
print(f"Preparing v{version}")
if sys.argv[1:] == ["--check"]:
    sys.exit(0)

libs = Path("build/libs")
jar = libs / f"gdynworld-{version}.jar"
creation = Path("creation-expansion") / libs / f"lordera-creation-{version}.jar"
demo = libs / f"gdynworld-scene-demo-{version}.zip"
for path, mod in [(jar, "gdynworld"), (creation, "lordera_creation")]:
    with ZipFile(path) as z:
        require(z.testzip() is None, f"Damaged archive: {path}")
        meta = tomllib.loads(z.read("META-INF/neoforge.mods.toml").decode())["mods"][0]
        actual = meta["version"]
        if actual == "${file.jarVersion}":
            manifest = z.read("META-INF/MANIFEST.MF").decode()
            actual = re.search(r"^Implementation-Version: (\S+)", manifest, re.M)[1]
        require((meta["modId"], actual) == (mod, version), f"Unexpected metadata: {path}")
with ZipFile(demo) as z:
    require(z.testzip() is None, "Damaged demo")
    require(z.read("mods/" + jar.name) == jar.read_bytes(), "Demo core differs")
    for part in ["pack.json", "server_scripts/demo/LockTool.java", "server_scripts/demo/AssemblyTool.java",
                 "client_scripts/demo/SceneOutline.java", "client_scripts/demo/LockView.java",
                 "assets/models/survey_orb.glb", "assets/models/lock_panel.glb"]:
        z.getinfo("gdynworld/packs/scene_demo/" + part)

out = Path("build/release")
out.mkdir()
with (out / "SHA256SUMS.txt").open("w", encoding="ascii", newline="\n") as sums:
    for path in [jar, creation, demo]:
        shutil.copyfile(path, out / path.name)
        sums.write(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n")
