"""领主纪元导出插件，Blender 4.2 以上。装法和用法见上一层的 README.md。"""
bl_info = {
    "name": "领主纪元导出 (Lord Era)",
    "author": "Lord Era",
    "version": (1, 0, 0),
    "blender": (4, 2, 0),
    "location": "3D 视图 > 侧栏（N）> 领主纪元",
    "category": "Import-Export",
}

import os

import bpy

from . import lordera_glb as glb


def _supported(options):
    """不同版本的 Blender 导出选项不一样，只传它认识的。"""
    known = bpy.ops.export_scene.gltf.get_rna_type().properties.keys()
    return {k: v for k, v in options.items() if k in known}


def _events(scene):
    """动作编辑器里打的标记（Marker > Show Pose Markers）换成秒。"""
    fps = scene.render.fps / scene.render.fps_base
    out = {}
    for action in bpy.data.actions:
        if len(action.pose_markers):
            start = action.frame_range[0]
            out[action.name] = [((m.frame - start) / fps, m.name) for m in action.pose_markers]
    return out


def _export(context, path, ratio, only_selected):
    """导出一档。ratio < 1 时临时给每个网格加一个精简修改器，导完撤掉。"""
    added = []
    try:
        if ratio < 1:
            for ob in context.view_layer.objects:
                if ob.type == "MESH" and not ob.name.upper().startswith(glb.COLLISION):
                    mod = ob.modifiers.new("LorderaLod", "DECIMATE")
                    mod.ratio = ratio
                    # 先精简，再跟骨架走
                    ob.modifiers.move(len(ob.modifiers) - 1, 0)
                    added.append((ob, mod))
        bpy.ops.export_scene.gltf(**_supported(dict(
            filepath=path, export_format="GLB", use_selection=only_selected, export_apply=True, export_yup=True,
            export_animations=True, export_animation_mode="ACTIONS", export_anim_slide_to_zero=True,
            export_force_sampling=True, export_optimize_animation_size=True, export_influence_nb=4,
            export_all_influences=False, export_extras=True, export_morph=False, export_cameras=False,
            export_lights=False, export_draco_mesh_compression_enable=False, export_image_format="AUTO")))
    finally:
        for ob, mod in added:
            ob.modifiers.remove(mod)
    with open(path, "rb") as f:
        doc, blob = glb.read(f.read())
    marks = glb.add_events(doc, _events(context.scene))
    data = glb.write(doc, blob)
    with open(path, "wb") as f:
        f.write(data)
    return marks, *glb.check(data)


class LORDERA_OT_export(bpy.types.Operator):
    bl_idname = "lordera.export"
    bl_label = "导出并检查"
    bl_description = "导出 GLB，带上动作标记，按游戏的限制检查一遍"

    def execute(self, context):
        s = context.scene.lordera
        path = bpy.path.ensure_ext(bpy.path.abspath(s.path), ".glb")
        if not os.path.isdir(os.path.dirname(path)):
            self.report({"ERROR"}, "文件夹不存在：" + os.path.dirname(path))
            return {"CANCELLED"}
        if context.mode != "OBJECT":
            bpy.ops.object.mode_set(mode="OBJECT")
        tiers = [("", 1.0)]
        if s.lods:
            tiers += [("_lod1", s.lod1), ("_lod2", s.lod2)]
        lines, failed = [], False
        for suffix, ratio in tiers:
            file = path[:-4] + suffix + ".glb"
            marks, bad, warn = _export(context, file, ratio, s.only_selected)
            failed |= bool(bad)
            lines.append(f"{os.path.basename(file)}：{'不能用' if bad else '可以用'}，{os.path.getsize(file) // 1024} KB，动画标记 {marks} 个")
            lines += ["✗ " + b for b in bad] + ["! " + w for w in warn]
        s.report = "\n".join(lines)
        self.report({"ERROR"} if failed else {"INFO"}, lines[0] if not failed else "有问题，看面板里的说明")
        return {"FINISHED"}


class LORDERA_OT_vat(bpy.types.Operator):
    bl_idname = "lordera.vat"
    bl_label = "烘顶点动画"
    bl_description = "把选中网格在场景帧范围内的形变烘成一张 PNG（布料、爆开的碎块），给 MeshFx.vat 用"

    @classmethod
    def poll(cls, context):
        return context.object is not None and context.object.type == "MESH"

    def execute(self, context):
        s, scene, ob = context.scene.lordera, context.scene, context.object
        was = scene.frame_current
        frames, order, count = [], [], None
        try:
            for frame in range(scene.frame_start, scene.frame_end + 1):
                scene.frame_set(frame)
                ev = ob.evaluated_get(context.evaluated_depsgraph_get())
                mesh = ev.to_mesh()
                try:
                    if count is None:
                        count = len(mesh.vertices)
                        mesh.calc_loop_triangles()
                        order = [v for t in mesh.loop_triangles for v in t.vertices]
                    if len(mesh.vertices) != count:
                        self.report({"ERROR"}, f"第 {frame} 帧点数变了，顶点动画要求每帧点数一样")
                        return {"CANCELLED"}
                    # Blender 朝上是 Z，游戏朝上是 Y
                    frames.append([(p.x, p.z, -p.y) for p in ((ob.matrix_world @ v.co) for v in mesh.vertices)])
                finally:
                    ev.to_mesh_clear()
        finally:
            scene.frame_set(was)
        try:
            rows, extent = glb.vat_rows(frames[0], frames, order)
        except ValueError as e:
            self.report({"ERROR"}, str(e))
            return {"CANCELLED"}
        path = os.path.splitext(bpy.path.abspath(s.path))[0]
        with open(path + "_vat.png", "wb") as f:
            f.write(glb.png(rows))
        with open(path + "_vat.txt", "w", encoding="utf-8") as f:   # 静止时的三角形，脚本照着加进 Mesh
            f.write("\n".join("%.5f %.5f %.5f" % frames[0][i] for i in order))
        s.report = f"{os.path.basename(path)}_vat.png：{len(order)} 个点 × {len(rows)} 帧\nextent 填 {extent:.5f}"
        return {"FINISHED"}


class LORDERA_PG_settings(bpy.types.PropertyGroup):
    path: bpy.props.StringProperty(name="文件", subtype="FILE_PATH", default="//model.glb",
                                   description="放到脚本包的 assets/models/ 里")
    only_selected: bpy.props.BoolProperty(name="只导出选中的", default=False)
    lods: bpy.props.BoolProperty(name="顺便导出远处两档", default=True, description="离得远时换成面更少的，自动命名 _lod1、_lod2")
    lod1: bpy.props.FloatProperty(name="中档面数", default=0.4, min=0.05, max=1, subtype="FACTOR")
    lod2: bpy.props.FloatProperty(name="远档面数", default=0.12, min=0.02, max=1, subtype="FACTOR")
    report: bpy.props.StringProperty()


class LORDERA_PT_panel(bpy.types.Panel):
    bl_label = "领主纪元"
    bl_space_type = "VIEW_3D"
    bl_region_type = "UI"
    bl_category = "领主纪元"

    def draw(self, context):
        s, col = context.scene.lordera, self.layout.column()
        col.prop(s, "path")
        col.prop(s, "only_selected")
        col.prop(s, "lods")
        if s.lods:
            col.prop(s, "lod1")
            col.prop(s, "lod2")
        col.operator("lordera.export", icon="EXPORT")
        col.operator("lordera.vat", icon="ANIM")
        if s.report:
            box = self.layout.box()
            for line in s.report.split("\n"):
                box.label(text=line, icon="ERROR" if line.startswith("✗") else "NONE")


CLASSES = (LORDERA_PG_settings, LORDERA_OT_export, LORDERA_OT_vat, LORDERA_PT_panel)


def register():
    for c in CLASSES:
        bpy.utils.register_class(c)
    bpy.types.Scene.lordera = bpy.props.PointerProperty(type=LORDERA_PG_settings)


def unregister():
    del bpy.types.Scene.lordera
    for c in reversed(CLASSES):
        bpy.utils.unregister_class(c)
