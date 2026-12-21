package com.drdisagree.glasslayer.xposed.systemui.oneui.player;

import com.drdisagree.glasslayer.xposed.hook.HookEnv;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;

/** The legacy XposedHelpers calls GlassPlayer uses, as plain reflection. */
final class XposedHelpers {

    private XposedHelpers() {}

    static Class<?> findClassIfExists(String name, ClassLoader classLoader) {
        try {
            return Class.forName(name, false, classLoader);
        } catch (Throwable ignored) {
            return HookEnv.INSTANCE.findClass(name);
        }
    }

    /** Last argument is the callback; the ones before it are the parameter types. */
    static void findAndHookMethod(Class<?> type, String name, Object... typesAndCallback) {
        XC_MethodHook callback = (XC_MethodHook) typesAndCallback[typesAndCallback.length - 1];
        Class<?>[] types = Arrays.copyOf(typesAndCallback, typesAndCallback.length - 1, Class[].class);
        try {
            Method method = type.getDeclaredMethod(name, types);
            XposedBridge.hook(method, callback);
        } catch (NoSuchMethodException e) {
            XposedBridge.log("GlassPlayer: no " + type.getName() + "." + name);
        }
    }

    static Object getObjectField(Object target, String name) {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
        throw new NoSuchFieldError(name);
    }

    static Object callMethod(Object target, String name, Object... args) {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != args.length) continue;
                try {
                    method.setAccessible(true);
                    return method.invoke(target, args);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            }
        }
        throw new NoSuchMethodError(name);
    }
}
