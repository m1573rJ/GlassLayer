package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay

/**
 * One UI's status bar pills (music, calls, timers...). Samsung builds them in OngoingChipAdapter,
 * not AOSP's compose chips: setChipBg gives each a rounded GradientDrawable tinted with the app
 * colour. We drop the tint for a light fill and glass the pill.
 */
object OneUiChipGlass {

    private const val ADAPTER = "${SystemUiModule.PACKAGE}.statusbar.phone.ongoingactivity.OngoingChipAdapter"
    private const val FILL = 0x33FFFFFF

    fun install(): Int = HookEnv.findClass(ADAPTER).hookAllAfter("setChipBg") { chain, _ ->
        val chip = chain.args.firstOrNull() as? ViewGroup ?: return@hookAllAfter
        OneUiLog.once("chip") { "view=${chip.javaClass.simpleName} bg=${chip.background?.javaClass?.simpleName}" }
        if (!GlassConfig.statusBarChipsActive) return@hookAllAfter
        (chip.background as? GradientDrawable)?.setColor(FILL)
        chip.backgroundTintList = null
        ViewGlassUnderlay.attach(chip, PrefKeys.STATUS_BAR_CHIPS, { GlassConfig.statusBarChipsActive }, { GlassConfig.statusBarChipTint })
    }
}
