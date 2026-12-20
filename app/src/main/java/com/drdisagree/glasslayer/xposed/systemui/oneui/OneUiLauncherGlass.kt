package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.app.Activity
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.Collections
import java.util.WeakHashMap

/**
 * One UI Home: the app drawer search bar, the drawer's "more" button and "Fechar tudo" in Recents.
 * Found by resource id name, each turned into a light glass capsule.
 */
object OneUiLauncherGlass {

    const val PACKAGE = "com.sec.android.app.launcher"
    // Ids from the One UI Home APK: the top-right button is "more_icon_button"; Recents has
    // "clear_all"; the drawer search box is "app_search_edit_text_container".
    private const val SEARCH_PILL = "app_search_edit_text_container"
    private val BUTTONS = setOf("more_icon_button", "clear_all")
    private const val FILL = 0x33808080

    private val watched = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val glassed = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val shapes = WeakHashMap<View, GradientDrawable>()

    fun install(): Int {
        return Activity::class.java.hookAllAfter("onPostResume") { chain, _ ->
            val activity = chain.thisObject as? Activity ?: return@hookAllAfter
            if (activity.packageName != PACKAGE) return@hookAllAfter
            val decor = activity.window?.decorView ?: return@hookAllAfter
            if (!watched.add(decor)) return@hookAllAfter
            decor.viewTreeObserver.addOnGlobalLayoutListener { scan(decor) }
        }
    }

    private fun scan(view: View) {
        if (view.isShown && view.width > 0) {
            val id = idName(view)
            if (id?.contains("search") == true) OneUiLog.once("launcher.id.$id") {
                "${view.javaClass.simpleName} ${view.width}x${view.height} bg=${view.background?.javaClass?.simpleName}"
            }
            // The drawer's visible pill: the search box itself. backgroundContainer is a hidden
            // full-width layer shown while searching, so it is left alone.
            if (id in BUTTONS || id == SEARCH_PILL) glass(view)
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) scan(view.getChildAt(i))
    }

    private fun glass(view: View) {
        if (!GlassConfig.buttonsActive) return
        val shape = shape(view)
        if (view.background !== shape) view.background = shape
        if (!glassed.add(view)) return
        ViewGlassUnderlay.attach(view, PrefKeys.BUTTONS, { GlassConfig.buttonsActive }, { GlassConfig.buttonTint })
        ViewGlassUnderlay.attachPress(view) { GlassConfig.buttonsActive }
    }

    private fun shape(view: View): Drawable = shapes.getOrPut(view) { GradientDrawable().apply { setColor(FILL) } }
        .apply { cornerRadius = view.height / 2f }

    private fun idName(view: View): String? =
        if (view.id == View.NO_ID) null else runCatching { view.resources.getResourceEntryName(view.id).lowercase() }.getOrNull()
}
