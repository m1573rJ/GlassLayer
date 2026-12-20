package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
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
        if (icon == null) return@hookAllAfter
        // ponytail: custom icons are drawn on a software layer, where the glass shader can't run; leave them flat.
        if (icon.layerType == View.LAYER_TYPE_SOFTWARE) return@hookAllAfter
        // Samsung's circle is not a plain shape (or sits on the parent), so it would hide the glass, as on the PIN keys.
        if (GlassConfig.powerMenuActive && SolidShapes.of(icon.background) == null) {
            icon.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(FILL) }
        }
        // Glass without Samsung's colours: the coloured circle is the bottom layer of the icon.
        if (GlassConfig.powerMenuActive) (icon.drawable?.mutate() as? android.graphics.drawable.LayerDrawable)
            ?.takeIf { it.numberOfLayers > 1 }?.getDrawable(0)?.alpha = 0
        ViewGlassUnderlay.attach(icon, PrefKeys.POWER_MENU, { GlassConfig.powerMenuActive }, { GlassConfig.powerMenuTint })
    }

    private const val FILL = 0x33FFFFFF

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
