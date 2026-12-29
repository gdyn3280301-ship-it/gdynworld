package com.gaodynasty.gdynworld.internal.script;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Unbound, definition-owned handles. Never retain an attachment or a retired script class in a global cache. */
final class ScriptInvoker {
    private final MethodHandle handle;
    final int arity;

    private ScriptInvoker(Method method, boolean update) {
        arity = method.getParameterCount();
        try {
            // A static script method accepts the same ignored receiver as Method.invoke.
            MethodHandle raw = MethodHandles.lookup().unreflect(method).asFixedArity();
            if (Modifier.isStatic(method.getModifiers())) raw = MethodHandles.dropArguments(raw, 0, Object.class);
            MethodType type = MethodType.genericMethodType(arity + 1);
            if (update) {
                type = type.changeReturnType(void.class);
                if (arity == 2) type = type.changeParameterType(2, int.class);
            }
            handle = raw.asType(type);
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException(method.toString(), e);
        }
    }

    // The component API already supplies an array. Spread it directly, including primitive parameters.
    static MethodHandle part(Method m) {
        try {
            return MethodHandles.lookup().unreflect(m).asFixedArity()
                    .asSpreader(Object[].class, m.getParameterCount())
                    .asType(MethodType.methodType(void.class, Object.class, Object[].class));
        } catch (IllegalAccessException e) {
            throw new IllegalArgumentException(m.toString(), e);
        }
    }

    static ScriptInvoker update(Method m) { return new ScriptInvoker(m, true); }
    static ScriptInvoker hook(Method m) { return m == null ? null : new ScriptInvoker(m, false); }

    void update(Object target, Object arg) throws Throwable { handle.invokeExact(target, arg); }
    void update(Object target, Object arg, int delta) throws Throwable { handle.invokeExact(target, arg, delta); }

    // Preserve the old exception boundary: only failures inside a script are wrapped.
    Object call(Object target) throws InvocationTargetException {
        try { return (Object)handle.invokeExact(target); }
        catch (Throwable cause) { throw new InvocationTargetException(cause); }
    }
    Object call(Object target, Object owner) throws InvocationTargetException {
        try { return (Object)handle.invokeExact(target, owner); }
        catch (Throwable cause) { throw new InvocationTargetException(cause); }
    }
    Object call(Object target, Object owner, Object argument) throws InvocationTargetException {
        try { return (Object)handle.invokeExact(target, owner, argument); }
        catch (Throwable cause) { throw new InvocationTargetException(cause); }
    }
    Object call(Object target, Object owner, Object argument, Object result) throws InvocationTargetException {
        try { return (Object)handle.invokeExact(target, owner, argument, result); }
        catch (Throwable cause) { throw new InvocationTargetException(cause); }
    }
}
