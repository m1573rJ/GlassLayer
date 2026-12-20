package com.drdisagree.glasslayer.xposed.apps

import android.content.pm.ApplicationInfo
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.prefs.ModulePrefs
import com.drdisagree.glasslayer.xposed.systemui.ButtonGlass
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.InstallerDialogGlass
import com.drdisagree.glasslayer.xposed.systemui.KeyboardGlass
import com.drdisagree.glasslayer.xposed.systemui.SettingsCardGlass
import com.drdisagree.glasslayer.xposed.systemui.SliderGlass
import com.drdisagree.glasslayer.xposed.systemui.SwitchGlass
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.concurrent.atomic.AtomicBoolean

object AppModule {

    val PACKAGES = setOf(
        "com.android.settings",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.sec.android.app.launcher"
    )

    private val started = AtomicBoolean(false)
    private val LAUNCHER_INSTALLERS = setOf("ViewGlassUnderlay", "OneUiLauncherGlass")

    private val installers: List<Pair<String, () -> Int>> = listOf(
        "ViewGlassUnderlay" to ViewGlassUnderlay::install,
        "SwitchGlass" to SwitchGlass::install,
        "SliderGlass" to SliderGlass::install,
        "ButtonGlass" to ButtonGlass::install,
        "SettingsCardGlass" to SettingsCardGlass::install,
        "InstallerDialogGlass" to InstallerDialogGlass::install,
        "KeyboardGlass" to KeyboardGlass::install,
        "OneUiSettingsGlass" to com.drdisagree.glasslayer.xposed.systemui.oneui.OneUiSettingsGlass::install,
        "OneUiLauncherGlass" to com.drdisagree.glasslayer.xposed.systemui.oneui.OneUiLauncherGlass::install
    )

    fun claim(): Boolean = started.compareAndSet(false, true)

    fun start(info: ApplicationInfo?) {
        GlassConfig.liveGlass = false
        ModulePrefs.init(HookEnv.module, info?.deviceProtectedDataDir)
        GlassConfig.reload()
        ModulePrefs.addListener {
            GlassConfig.reload()
            try {
                SwitchGlass.refresh()
                SliderGlass.refresh()
                ButtonGlass.refresh()
                SettingsCardGlass.refresh()
                InstallerDialogGlass.refresh()
                KeyboardGlass.refresh()
                ViewGlassUnderlay.refresh()
            } catch (throwable: Throwable) {
                HookEnv.log("Refresh failed", throwable)
            }
        }
        // One UI Home only gets its own targets; the generic button and card hooks were glassing its
        // toasts and search frame.
        val launcher = info?.packageName == com.drdisagree.glasslayer.xposed.systemui.oneui.OneUiLauncherGlass.PACKAGE
        installers.filter { !launcher || it.first in LAUNCHER_INSTALLERS }.forEach { (name, install) ->
            try {
                HookEnv.owner = name
                val hooks = install()
                HookEnv.log(if (hooks > 0) "App $name: $hooks hooks" else "App $name: no hooks matched")
            } catch (throwable: Throwable) {
                HookEnv.log("App $name install failed", throwable)
            }
        }
        HookEnv.owner = ""
    }
}
