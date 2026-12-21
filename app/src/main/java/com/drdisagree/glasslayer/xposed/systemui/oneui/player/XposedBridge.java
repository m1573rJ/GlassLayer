package com.drdisagree.glasslayer.xposed.systemui.oneui.player;

import com.drdisagree.glasslayer.xposed.hook.HookEnv;
import com.drdisagree.glasslayer.xposed.hook.HooksKt;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;

/** The two legacy XposedBridge calls GlassPlayer uses, on top of [HooksKt.intercept]. */
final class XposedBridge {

    static int hooks = 0;

    private XposedBridge() {}

    static void log(String message) {
        HookEnv.INSTANCE.log(message, null);
    }

    static void hookAllMethods(Class<?> type, String name, XC_MethodHook callback) {
        if (type == null) return;
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals(name)) hook(method, callback);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneaky(Throwable t) throws T {
        throw (T) t;
    }

    static void hook(Executable executable, XC_MethodHook callback) {
        Object handle = HooksKt.intercept(executable, chain -> {
            XC_MethodHook.MethodHookParam param = new XC_MethodHook.MethodHookParam();
            param.method = executable;
            param.thisObject = chain.getThisObject();
            param.args = chain.getArgs().toArray();
            try {
                callback.beforeHookedMethod(param);
            } catch (Throwable t) {
                log("GlassPlayer before " + executable.getName() + ": " + t);
            }
            if (param.returnEarly) return param.result;
            try {
                param.result = chain.proceed(param.args);
            } catch (Throwable t) {
                throw XposedBridge.<RuntimeException>sneaky(t);
            }
            try {
                callback.afterHookedMethod(param);
            } catch (Throwable t) {
                log("GlassPlayer after " + executable.getName() + ": " + t);
            }
            return param.result;
        });
        if (handle != null) hooks++;
    }
}
