package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.WeakHashMap

/**
 * Liquid glass for the One UI lock screen shortcuts and PIN keys.
 *
 * Both are round, but neither has a plain shape background the shared view glass can read:
 * KeyguardSecAffordanceView paints its circles in onDraw, and SecNumPadKey uses a
 * SeslRecoilDrawable. So we hand the glass an oval the size of the view as its shape.
 */
object OneUiLockscreenGlass {

    private const val SHORTCUT = "${SystemUiModule.PACKAGE}.statusbar.KeyguardSecAffordanceView"
    private const val PIN_KEY = "com.android.keyguard.SecNumPadKey"
    private const val FILL = 0x33FFFFFF

    private val ovals = WeakHashMap<View, GradientDrawable>()

    fun install(): Int {
        var hooks = 0
        hooks += HookEnv.findClass(SHORTCUT).hookAllAfter("onLayout") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            ViewGlassUnderlay.attach(
                view, PrefKeys.LOCKSCREEN_SHORTCUTS, { GlassConfig.lockscreenShortcutsActive }, { GlassConfig.lockscreenShortcutTint },
                source = ::oval
            )
        }
        listOf("onLayout", "updateViewStyle").forEach { method ->
            hooks += HookEnv.findClass(PIN_KEY).hookAllAfter(method) { chain, _ ->
                val view = chain.thisObject as? View ?: return@hookAllAfter
                ViewGlassUnderlay.attach(view, PrefKeys.BOUNCER, { GlassConfig.bouncerActive }, { GlassConfig.bouncerTint }, source = ::oval)
            }
        }
        return hooks
    }

    private fun oval(view: View): Drawable {
        val oval = ovals.getOrPut(view) {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(FILL)
            }
        }
        val size = minOf(view.width, view.height)
        val left = (view.width - size) / 2
        val top = (view.height - size) / 2
        if (oval.bounds.width() != size || oval.bounds.left != left) oval.setBounds(left, top, left + size, top + size)
        return oval
    }
}
