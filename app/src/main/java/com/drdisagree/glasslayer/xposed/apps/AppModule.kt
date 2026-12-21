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
        "com.sec.android.app.launcher",
        "com.samsung.android.biometrics.app.setting",
        "com.samsung.android.app.galaxyfinder"
    )

    private val started = AtomicBoolean(false)
    private val ONLY_INSTALLERS = mapOf(
        "com.sec.android.app.launcher" to setOf("ViewGlassUnderlay", "OneUiLauncherGlass"),
        "com.samsung.android.biometrics.app.setting" to setOf("OneUiFingerprintGlass"),
        "com.samsung.android.app.galaxyfinder" to setOf("ViewGlassUnderlay", "OneUiLauncherGlass")
    )

    private val installers: List<Pair<String, () -> Int>> = listOf(
        "ViewGlassUnderlay" to ViewGlassUnderlay::install,
        "SwitchGlass" to SwitchGlass::install,
        "SliderGlass" to SliderGlass::install,
        "ButtonGlass" to ButtonGlass::install,
        "SettingsCardGlass" to SettingsCardGlass::install,
        "InstallerDialogGlass" to InstallerDialogGlass::install,
        "KeyboardGlass" to KeyboardGlass::install,
        "OneUiSettingsGlass" to com.drdisagree.glasslayer.xposed.systemui.oneui.OneUiSettingsGlass::install,
        "OneUiLauncherGlass" to com.drdisagree.glasslayer.xposed.systemui.oneui.OneUiLauncherGlass::install,
        "OneUiFingerprintGlass" to com.drdisagree.glasslayer.xposed.systemui.oneui.OneUiFingerprintGlass::install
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
        // One UI Home and the biometrics app only get their own targets; the generic button and
        // card hooks were glassing the launcher's toasts and search frame.
        val only = ONLY_INSTALLERS[info?.packageName]
        installers.filter { (name, _) ->
            if (only != null) name in only else name !in ONLY_INSTALLERS.values.flatten().toSet() - "ViewGlassUnderlay"
        }.forEach { (name, install) ->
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
