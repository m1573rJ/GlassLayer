package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.view.View
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.field
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.LockscreenClockGlass

/**
 * The in-display fingerprint icon. One UI draws it in its biometrics app, not SystemUI, inside
 * UdfpsKeyguardSensorWindow (class and field names from teamallgit/ColorOS-MusicPlayer-OneUI).
 * The icon becomes clear glass refracting the lock wallpaper, like the clock digits.
 */
object OneUiFingerprintGlass {

    const val PACKAGE = "com.samsung.android.biometrics.app.setting"
    private const val WINDOWS = "$PACKAGE.fingerprint."
    private val WINDOW_CLASSES = listOf("UdfpsKeyguardSensorWindow", "UdfpsSensorWindow")
    private val METHODS = listOf("showSensorIcon", "setSensorIcon", "setSensorVisibility", "initSensorLayout")

    fun install(): Int = WINDOW_CLASSES.sumOf { name ->
        val cls = HookEnv.findClass(WINDOWS + name)
        METHODS.sumOf { method ->
            cls.hookAllAfter(method) { chain, _ ->
                val icon = chain.thisObject.field("mFpIconContainer") as? View ?: return@hookAllAfter
                OneUiLog.once("fingerprint.$name") { "icon=${icon.javaClass.simpleName} ${icon.width}x${icon.height}" }
                LockscreenClockGlass.watch(icon) { GlassConfig.fingerprintActive }
            }
        }
    }
}
