package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.view.View
import com.drdisagree.glasslayer.xposed.compose.ComposeToolkit
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.hook.hookMatching
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.oneui.player.PlayerGlass

/**
 * The media output panel (tap "Saída de mídia" on the media card): a Compose view,
 * MediaOutputView, whose device rows paint theme.ColorKt.cardBackground, a near-opaque dark.
 * The rows get a light translucent fill and the whole panel live glass behind it.
 */
object OneUiMediaOutputGlass {

    private const val PKG = "${SystemUiModule.PACKAGE}.media.mediaoutput"
    private const val ROW_FILL = 0x1FFFFFFF
    private const val RADIUS_DP = 26f

    fun install(): Int {
        var hooks = HookEnv.findClass("$PKG.compose.theme.ColorKt").hookMatching(Regex("cardBackground")) { chain ->
            val color = chain.proceed()
            if (GlassConfig.mediaActive) ComposeToolkit.colorOf(ROW_FILL) else color
        }
        hooks += HookEnv.findClass("$PKG.MediaOutputView").hookAllAfter("onAttachedToWindow") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            OneUiLog.once("media.output") { "${view.width}x${view.height} bg=${view.background?.javaClass?.simpleName}" }
            val density = view.resources.displayMetrics.density
            PlayerGlass.attach(view) { RADIUS_DP * density }
        }
        return hooks
    }
}
