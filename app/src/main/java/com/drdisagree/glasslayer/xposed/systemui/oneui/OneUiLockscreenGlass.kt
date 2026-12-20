package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.LockscreenClockGlass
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
    private const val FACE_WIDGET = "${SystemUiModule.PACKAGE}.facewidget.plugin.FaceWidgetContainerWrapper"
    private const val CLOCK_BASE = "com.samsung.android.uniform.widget.clock.AbsClockView"

    private val ovals = WeakHashMap<View, GradientDrawable>()
    private val clocks = WeakHashMap<View, Boolean>()

    fun install(): Int {
        var hooks = 0
        hooks += HookEnv.findClass(SHORTCUT).hookAllAfter("onLayout") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            OneUiLog.once("lock.shortcut")
            ViewGlassUnderlay.attach(
                view, PrefKeys.LOCKSCREEN_SHORTCUTS, { GlassConfig.lockscreenShortcutsActive }, { GlassConfig.lockscreenShortcutTint },
                source = ::oval
            )
        }
        listOf("onLayout", "updateViewStyle").forEach { method ->
            hooks += HookEnv.findClass(PIN_KEY).hookAllAfter(method) { chain, _ ->
                val view = chain.thisObject as? View ?: return@hookAllAfter
                OneUiLog.once("lock.pin") { "via=$method" }
                ViewGlassUnderlay.attach(view, PrefKeys.BOUNCER, { GlassConfig.bouncerActive }, { GlassConfig.bouncerTint }, source = ::oval)
            }
        }
        // The clock comes from the AOD Service plugin (its own class loader), so we can't hook its
        // classes by name. SystemUI hands us the plugin's container here; we find the clock views
        // in it and give them to the stock glass clock renderer.
        hooks += HookEnv.findClass(FACE_WIDGET).hookAllAfter("initPlugin") { chain, _ ->
            val container = chain.args.getOrNull(1) as? View ?: return@hookAllAfter
            OneUiLog.once("lock.facewidget") { "container=${container.javaClass.name}" }
            scanClocks(container)
            // No AbsClockView in this style: let the stock clock detector pick digit views itself.
            if (clocks.isEmpty()) LockscreenClockGlass.watchCustom(container)
            // ponytail: rescans on every layout; a style change swaps the clock view in place.
            container.viewTreeObserver.addOnGlobalLayoutListener { scanClocks(container) }
        }
        return hooks
    }

    private fun scanClocks(view: View) {
        if (isClock(view)) {
            if (clocks.put(view, true) == null) {
                OneUiLog.once("lock.clock") { "view=${view.javaClass.name}" }
                LockscreenClockGlass.watchCustom(view)
            }
            return
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) scanClocks(view.getChildAt(i))
    }

    private fun isClock(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if (type.name == CLOCK_BASE) return true
            type = type.superclass
        }
        return false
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
