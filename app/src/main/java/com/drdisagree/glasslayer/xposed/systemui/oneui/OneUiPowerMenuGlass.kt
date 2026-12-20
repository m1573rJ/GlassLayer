package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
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
        val icon = (chain.args.firstOrNull() as? View)?.let(::iconOf)
        OneUiLog.once("power.item") { "icon=${icon?.javaClass?.name} layer=${icon?.layerType}" }
        if (icon == null) return@hookAllAfter
        // ponytail: custom icons are drawn on a software layer, where the glass shader can't run; leave them flat.
        if (icon.layerType == View.LAYER_TYPE_SOFTWARE) return@hookAllAfter
        ViewGlassUnderlay.attach(icon, PrefKeys.POWER_MENU, { GlassConfig.powerMenuActive }, { GlassConfig.powerMenuTint })
    }

    private fun iconOf(view: View): ImageView? {
        if (view is ImageView && view.background != null) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) iconOf(view.getChildAt(i))?.let { return it }
        return null
    }
}
