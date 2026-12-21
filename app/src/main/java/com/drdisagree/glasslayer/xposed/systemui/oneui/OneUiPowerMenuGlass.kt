package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SolidShapes
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay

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
        // Two kinds of view come through setViewAttrs (framework GlobalActionsContentItemView):
        // the actions, whose round icon ImageView (ID_ICON) paints Samsung's coloured circle in its
        // drawable, and the "Side key settings" button, a raised GradientDrawable with no icon.
        // Both get live glass behind them, like the quick panel tiles, with the glyph kept on top.
        val target: View
        if (icon != null) {
            if (icon.layerType == View.LAYER_TYPE_SOFTWARE) return@hookAllAfter
            (icon.drawable?.mutate() as? android.graphics.drawable.LayerDrawable)
                ?.takeIf { it.numberOfLayers > 1 }?.getDrawable(0)?.alpha = 0
            if (SolidShapes.of(icon.background) == null) {
                icon.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(FILL) }
            }
            target = icon
        } else {
            target = root?.let(::withAnyBackground) ?: return@hookAllAfter
            val shape = SolidShapes.of(target.background) ?: return@hookAllAfter
            shape.mutate()
            (target.background as? GradientDrawable ?: shape).setColor(FILL)
        }
        OneUiLog.once("power.glass.${target.javaClass.simpleName}") { "${target.width}x${target.height} bg=${target.background?.javaClass?.simpleName}" }
        ViewGlassUnderlay.attach(target, PrefKeys.POWER_MENU, { GlassConfig.powerMenuActive }, { GlassConfig.powerMenuTint })
        ViewGlassUnderlay.attachPress(target) { GlassConfig.powerMenuActive }
    }

    private const val FILL = 0x33FFFFFF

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
