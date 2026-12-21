package com.drdisagree.glasslayer.xposed.systemui.oneui.player;

import java.lang.reflect.Member;

/** Legacy Xposed callback shape, so the ported GlassPlayer code runs on libxposed unchanged. */
public abstract class XC_MethodHook {

    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {}

    protected void afterHookedMethod(MethodHookParam param) throws Throwable {}

    public static final class MethodHookParam {
        public Member method;
        public Object thisObject;
        public Object[] args;
        Object result;
        boolean returnEarly;

        public Object getResult() { return result; }

        public void setResult(Object value) {
            result = value;
            returnEarly = true;
        }
    }
}
