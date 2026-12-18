"""Run after gradlew build. Bundle the creative tools without the stick-triggered physics demo."""
import json
import re
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

demo = Path(__file__).resolve().parent
root = demo.parents[1]
version = re.search(r"^mod_version=(\S+)", (root / "gradle.properties").read_text(), re.M)[1]
jar = root / f"build/libs/gdynworld-{version}.jar"
with ZipFile(jar) as core:
    if core.testzip() or version not in core.read("META-INF/neoforge.mods.toml").decode():
        raise ValueError("Invalid core jar")
    for name in ("PartRay", "MovingSpaces", "SpatialNode", "RigidBodies"):
        core.getinfo(f"com/gaodynasty/gdynworld/api/physics/{name}.class")
    if any("crystaltest/" in path for path in core.namelist()):
        raise ValueError("Test classes in core")

pack = "gdynworld/packs/scene_demo/"
out = jar.with_name(f"gdynworld-scene-demo-{version}.zip")
with ZipFile(out, "w", compression=ZIP_DEFLATED) as bundle:
    bundle.write(jar, "mods/" + jar.name)
    bundle.writestr(pack + "pack.json", json.dumps(dict(
        id="scene_demo", version=version, apiVersion="0.3", name="Scene Demo")))
    for pattern in ("server_scripts/demo/*.java", "client_scripts/demo/*.java",
                    "assets/models/lock_*.glb", "lang/*.json"):
        for file in sorted(demo.glob(pattern)):
            if file.name == "RigidPair.java":
                continue
            data = file.read_bytes()
            if file.suffix == ".java":
                data = data.replace(b"local:models/", b"scene_demo:models/")
            bundle.writestr(pack + file.relative_to(demo).as_posix(), data)
    bundle.write(demo.parent / "glb-tool/assets/models/survey_orb.glb",
                 pack + "assets/models/survey_orb.glb")
    bundle.write(demo / "QUICKSTART.md", "GdynWorld-Scene-Demo.md")
print(out)
