package com.gaodynasty.gdynworld.internal.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * 跳过与 Sodium {@code @Overwrite} 冲突的原版地形挂点（装了 Sodium 时改由 {@code gdynworld.sodium.mixins.json} 接管）。
 */
public final class GdynMixinPlugin implements IMixinConfigPlugin {
    private boolean sodiumLoaded, irisLoaded;
    private boolean veilLoaded;
    private boolean compactStates;

    @Override
    public void onLoad(String mixinPackage) {
        var mods = LoadingModList.get();
        // 注册方块时就要用，来不及读设置；要关用启动参数 -Dlordera.compactStates=false
        compactStates = !"false".equals(System.getProperty("lordera.compactStates")) && (mods == null || mods.getModFileById("ferritecore") == null);
        veilLoaded = mods != null && mods.getModFileById("veil") != null;
        irisLoaded = mods != null && mods.getModFileById("iris") != null;
        sodiumLoaded = mods != null && mods.getModFileById("sodium") != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".VeilUniformMixin")) return veilLoaded;
        if (mixinClassName.endsWith(".StateHolderMixin")) return compactStates;
        if ((sodiumLoaded || irisLoaded) && mixinClassName.endsWith(".NpcBufferMixin")) return false;
        if (sodiumLoaded && mixinClassName.endsWith(".LevelRendererVanillaTerrainMixin")) {
            return false;
        }
        return true;
    }

    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (!mixinClassName.endsWith(".VeilUniformMixin")) return;
        for (var method : targetClass.methods) {
            // Match only Veil's discovery loop, not vanilla or other mods' uniform lookups.
            if (!method.name.endsWith("updateLocations") || !method.desc.endsWith("/CallbackInfo;)V")) continue;
            boolean veil = false;
            MethodInsnNode active = null;
            for (var insn : method.instructions) {
                if (insn instanceof FieldInsnNode f && f.owner.equals("foundry/veil/Veil")) veil = true;
                if (insn instanceof MethodInsnNode call && call.owner.equals("org/lwjgl/opengl/GL20C")
                        && call.name.equals("glGetActiveUniform")) active = call;
            }
            if (veil && active != null) guardUniformBlockMembers(method, active);
        }
    }

    private static void guardUniformBlockMembers(MethodNode method, MethodInsnNode active) {
        // glGetActiveUniform(this.programId, index, maxLength, size, type)
        var arg = active.getPrevious();
        for (int opcode : new int[]{Opcodes.ALOAD, Opcodes.ALOAD, Opcodes.ILOAD}) {
            if (!(arg instanceof VarInsnNode) || arg.getOpcode() != opcode) return;
            arg = arg.getPrevious();
        }
        if (!(arg instanceof VarInsnNode index) || index.getOpcode() != Opcodes.ILOAD
                || !(index.getPrevious() instanceof FieldInsnNode program)
                || program.getOpcode() != Opcodes.GETFIELD || !program.desc.equals("I")
                || !(program.getPrevious() instanceof VarInsnNode self) || self.var != 0
                || self.getOpcode() != Opcodes.ALOAD) return;

        for (var insn = active.getNext(); insn != null; insn = insn.getNext()) {
            if (!(insn instanceof MethodInsnNode call) || !call.owner.equals("java/util/Map")
                    || !call.name.equals("containsKey") || !(call.getNext() instanceof JumpInsnNode skip)
                    || skip.getOpcode() != Opcodes.IFNE) continue;
            var next = skip.label.getNext();
            while (next != null && next.getOpcode() < 0) next = next.getNext();
            if (!(next instanceof IincInsnNode step) || step.var != index.var || step.incr != 1) return;

            // Reuse Veil's existing continue branch. Block members have no individual location.
            var guard = new InsnList();
            guard.add(self.clone(null));
            guard.add(program.clone(null));
            guard.add(index.clone(null));
            guard.add(new LdcInsnNode(0x8A3A)); // GL_UNIFORM_BLOCK_INDEX
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "org/lwjgl/opengl/GL31C",
                    "glGetActiveUniformsi", "(III)I", false));
            guard.add(new JumpInsnNode(Opcodes.IFGE, skip.label));
            method.instructions.insert(skip, guard);
            return;
        }
    }
}
