package com.gaodynasty.gdynworld.internal.physics.solver;

import java.lang.invoke.MethodHandle;

/** Resolve optional acceleration lazily. No provider class is loaded for disabled operations. */
final class NativeSolver {
    private static final String PROVIDER = "com.gaodynasty.lordera.performance.Performance";
    static final boolean CCD = Boolean.getBoolean("lordera.physics.nativeCcd");

    private NativeSolver() {}

    private static final class Dynamics {
        static final MethodHandle[] OPS = operations("nativeDynamics", "bindDynamicsV1");
    }

    private static final class Contacts {
        static final MethodHandle[] GEOMETRY = operations("nativeGeometry", "bindGeometryV1");
        static final MethodHandle HANDLE = Kernel.SIZE == 952
                ? bind("nativeContacts", "bindContactsV2", MethodHandle.class) : null;
    }

    static MethodHandle[] dynamics() { return Dynamics.OPS; }
    static MethodHandle[] geometry() { return Contacts.GEOMETRY; }
    static MethodHandle contacts() { return Contacts.HANDLE; }

    private static MethodHandle[] operations(String option, String method) {
        MethodHandle[] ops = bind(option, method, MethodHandle[].class);
        return ops != null && ops.length == 3 ? ops : null;
    }

    private static <T> T bind(String option, String method, Class<T> type) {
        if (!Boolean.getBoolean("lordera.physics." + option)) return null;
        try {
            return type.cast(Class.forName(PROVIDER).getMethod(method).invoke(null));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }
}
