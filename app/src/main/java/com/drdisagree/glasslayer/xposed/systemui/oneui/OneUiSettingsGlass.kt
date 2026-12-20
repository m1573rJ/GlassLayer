package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SolidShapes
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.Collections
import java.util.WeakHashMap

/**
 * Samsung Settings the iOS way: lists stay solid, the floating search bar becomes glass
 * (switches and sliders are handled by SwitchGlass / SliderGlass).
 *
 * The search bar is found at runtime instead of by class name, so it survives Settings updates:
 * the first pill-shaped view with a background whose id name contains "search".
 */
object OneUiSettingsGlass {

    private const val PILL_RATIO = 2
    private const val FILL = 0x33808080
    private val watched = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun install(): Int = Activity::class.java.hookAllAfter("onPostResume") { chain, _ ->
        val activity = chain.thisObject as? Activity ?: return@hookAllAfter
        // One UI Home has its own handling; here the wide drawer frame would be mistaken for a bar.
        if (activity.packageName == OneUiLauncherGlass.PACKAGE) return@hookAllAfter
        val decor = activity.window?.decorView ?: return@hookAllAfter
        if (!watched.add(decor)) return@hookAllAfter
        // ponytail: scans the tree on layout until the bar is found; stops once glassed.
        decor.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                val bar = searchBarOf(decor) ?: return
                decor.viewTreeObserver.removeOnGlobalLayoutListener(this)
                OneUiLog.once("settings.search") { "id=${idName(bar)} bg=${bar.background?.javaClass?.name}" }
                // SESL draws the pill with SeslShapeDrawable, which the glass can't read and which
                // would cover it; swap in a light capsule like the PIN keys.
                if (GlassConfig.settingsCardsActive && SolidShapes.of(bar.background) == null) {
                    bar.background = GradientDrawable().apply { cornerRadius = bar.height / 2f; setColor(FILL) }
                }
                ViewGlassUnderlay.attach(bar, PrefKeys.SETTINGS_CARDS, { GlassConfig.settingsCardsActive }, { GlassConfig.settingsCardTint })
            }
        })
    }

    private fun searchBarOf(view: View): View? {
        if (view.background != null && view.width >= view.height * PILL_RATIO && view.height > 0 &&
            idName(view)?.contains("search") == true
        ) {
            return view
        }
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) searchBarOf(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun idName(view: View): String? =
        if (view.id == View.NO_ID) null else runCatching { view.resources.getResourceEntryName(view.id).lowercase() }.getOrNull()
}
