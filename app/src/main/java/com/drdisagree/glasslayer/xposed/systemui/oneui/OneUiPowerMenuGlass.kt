package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig

/**
 * Liquid glass for the One UI power menu.
 *
 * The menu lives in Samsung's framework (framework.jar), not in the SystemUI APK, but it is
 * inflated inside the SystemUI process. Each button is built by
 * GlobalActionsContentItemView.setViewAttrs(view, ...): the round coloured circle is the
 * background of the icon ImageView, so that ImageView gets the shared view glass.
 */
object OneUiPowerMenuGlass {

    private const val ITEM_VIEW = "com.samsung.android.globalactions.presentation.view.GlobalActionsContentItemView"

    fun install(): Int = HookEnv.findClass(ITEM_VIEW).hookAllAfter("setViewAttrs") { chain, _ ->
        // The report showed nothing under the first argument; search the item view itself.
        val root = chain.args.firstOrNull() as? View ?: chain.thisObject as? View
        val icon = root?.let(::iconOf) ?: (chain.thisObject as? View)?.let(::iconOf)
        OneUiLog.once("power.item") { "icon=${icon?.javaClass?.name} bg=${icon?.background?.javaClass?.name} img=${icon?.drawable?.javaClass?.simpleName} layer=${icon?.layerType}" }
        OneUiLog.once("power.tree") { root?.let { tree(it, 0).joinToString() } ?: "none" }
        if (!GlassConfig.powerMenuActive) return@hookAllAfter
        // Same clear glass as the drawer search (refracts the wallpaper): a faint neutral plate so
        // the opaque glyph or label stands out on it. Samsung's colour is neutralised to white.
        val target = icon ?: root?.let(::withAnyBackground) ?: return@hookAllAfter
        val plate = (icon?.drawable?.mutate() as? android.graphics.drawable.LayerDrawable)
            ?.takeIf { it.numberOfLayers > 1 }?.getDrawable(0) ?: target.background?.mutate()
        plate?.colorFilter = android.graphics.PorterDuffColorFilter(android.graphics.Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN)
        plate?.alpha = PLATE_ALPHA
        com.drdisagree.glasslayer.xposed.systemui.LockscreenClockGlass.watch(target) { GlassConfig.powerMenuActive }
    }

    private const val PLATE_ALPHA = 64

    private fun tree(view: View, depth: Int): List<String> {
        val own = listOf("${"-".repeat(depth)}${view.javaClass.simpleName}:${view.background?.javaClass?.simpleName}")
        if (view !is ViewGroup || depth >= 4) return own
        return own + (0 until view.childCount).flatMap { tree(view.getChildAt(it), depth + 1) }
    }

    private fun withAnyBackground(view: View): View? {
        if (view.background != null) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) withAnyBackground(view.getChildAt(i))?.let { return it }
        return null
    }


    // The action icon: the ImageView with a background, else the first ImageView.
    private fun iconOf(view: View): ImageView? = withBackground(view) ?: firstImage(view)

    private fun firstImage(view: View): ImageView? {
        if (view is ImageView) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) firstImage(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun withBackground(view: View): ImageView? {
        if (view is ImageView && view.background != null) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) withBackground(view.getChildAt(i))?.let { return it }
        return null
    }
}
