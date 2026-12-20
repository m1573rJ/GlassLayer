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
 * Found by resource id name (the launcher APK isn't mapped here), each turned into a light glass
 * capsule. ponytail: id-name guesses; the "launcher.ids" log lists what was seen if one misses.
 */
object OneUiLauncherGlass {

    const val PACKAGE = "com.sec.android.app.launcher"
    private val SEARCH = listOf("search")
    private val CLEAR = listOf("clear_all", "close_all", "clearall")
    private val MORE = listOf("more", "menu", "option")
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
            if (id != null) {
                OneUiLog.once("launcher.id.$id") { "${view.javaClass.simpleName} ${view.width}x${view.height}" }
                val pill = view.width >= view.height * 2
                val square = view.width in (view.height * 2 / 3)..(view.height * 3 / 2)
                when {
                    pill && SEARCH.any(id::contains) && view.background != null -> glass(view)
                    CLEAR.any(id::contains) -> glass(view)
                    square && MORE.any(id::contains) && view.height < view.resources.displayMetrics.density * 96 -> glass(view)
                }
            }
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
