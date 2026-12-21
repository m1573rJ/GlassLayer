package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.hook.intercept
import com.drdisagree.glasslayer.xposed.systemui.ClockEffectGuard
import com.drdisagree.glasslayer.xposed.systemui.ClockWallpaper
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.LockscreenClockGlass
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
    private val BUTTONS = setOf("more_icon_button", "clear_all", "moreoption")
    private const val SETTLE_MS = 100L
    private const val FOLDER_COLOR = "colorbackground"
    private const val FOLDER_BLUR = "blur_background"
    private const val FOLDER_STROKE = "stroke_background"
    private const val FOLDER_RADIUS_DP = 28f
    private const val FILL = 0x33808080

    private val watched = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val glassed = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val clear = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val ICON_VIEWS = setOf("IconViewImpl", "FolderIconViewImpl")
    private val idNames = HashMap<Int, String?>()
    private val shapes = WeakHashMap<View, GradientDrawable>()

    fun install(): Int {
        // One UI Home resets render effects on its icons, which wiped the glass. Keep ours: drop
        // resets on icons we glass, unless the clock glass itself is the caller.
        val guard = runCatching {
            View::class.java.getDeclaredMethod("setRenderEffect", android.graphics.RenderEffect::class.java).intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null && view in clear && !ClockEffectGuard.applying && GlassConfig.launcherActive) null else chain.proceed()
            }
        }.getOrNull()
        return (if (guard != null) 1 else 0) + Activity::class.java.hookAllAfter("onPostResume") { chain, _ ->
            val activity = chain.thisObject as? Activity ?: return@hookAllAfter
            if (activity.packageName != PACKAGE) return@hookAllAfter
            ClockWallpaper.preferHome = true
            val decor = activity.window?.decorView ?: return@hookAllAfter
            if (!watched.add(decor)) return@hookAllAfter
            decor.viewTreeObserver.addOnGlobalLayoutListener { OneUiScan.later(decor) { scan(decor) } }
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
            if (id in BUTTONS) glass(view)
            // The launcher can't capture the screen, so the search pill and icons refract the home
            // wallpaper, the way the lock screen clock does: clear glass shapes, like iOS clear icons.
            if (id == SEARCH_PILL) clearGlass(view)
            // Open folder popup: hide Samsung's colour layer and glass the blur layer as the card.
            if (id == FOLDER_COLOR) view.alpha = if (GlassConfig.launcherActive) 0f else 1f
            if (id == FOLDER_BLUR) glass(view, folderRadius(view))
        }
        if (view.javaClass.simpleName in ICON_VIEWS && view.isShown && view.width > 0) clearGlass(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) scan(view.getChildAt(i))
    }

    private fun clearGlass(view: View) {
        if (!clear.add(view)) return
        OneUiLog.once("launcher.clear.${view.javaClass.simpleName}") { "${view.width}x${view.height} layer=${view.layerType} hw=${view.isHardwareAccelerated}" }
        LockscreenClockGlass.watch(view, SETTLE_MS) { GlassConfig.launcherActive }
    }

    // The folder card's corners come from its stroke layer, a rounded GradientDrawable.
    private fun folderRadius(view: View): Float {
        val parent = view.parent as? ViewGroup
        val stroke = (0 until (parent?.childCount ?: 0)).map { parent!!.getChildAt(it) }.firstOrNull { idName(it) == FOLDER_STROKE }
        return (stroke?.background as? GradientDrawable)?.cornerRadius?.takeIf { it > 0f }
            ?: FOLDER_RADIUS_DP * view.resources.displayMetrics.density
    }

    private fun glass(view: View, radius: Float? = null) {
        if (!GlassConfig.launcherActive) return
        val shape = shape(view).apply { if (radius != null) cornerRadius = radius }
        if (view.background !== shape) view.background = shape
        if (!glassed.add(view)) return
        ViewGlassUnderlay.attach(view, PrefKeys.BUTTONS, { GlassConfig.launcherActive }, { GlassConfig.buttonTint })
        ViewGlassUnderlay.attachPress(view) { GlassConfig.launcherActive }
    }

    private fun shape(view: View): GradientDrawable = shapes.getOrPut(view) { GradientDrawable().apply { setColor(FILL) } }
        .apply { cornerRadius = view.height / 2f }

    // Cached: the tree is walked on every layout pass (scrolling included), and resource name
    // lookups per view per pass were part of the lag.
    private fun idName(view: View): String? {
        val id = view.id
        if (id == View.NO_ID) return null
        return idNames.getOrPut(id) { runCatching { view.resources.getResourceEntryName(id).lowercase() }.getOrNull() }
    }
}
