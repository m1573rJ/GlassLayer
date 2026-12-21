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
import com.drdisagree.glasslayer.xposed.systemui.SolidShapes
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.Collections
import java.util.WeakHashMap

/**
 * One UI Home: the app drawer search bar, the drawer's "more" button and "Fechar tudo" in Recents.
 * Found by resource id name, each turned into a light glass capsule.
 */
object OneUiLauncherGlass {

    const val PACKAGE = "com.sec.android.app.launcher"
    // Finder: the search screen (suggested apps, settings topics, recent searches panels).
    private const val FINDER = "com.samsung.android.app.galaxyfinder"
    // Ids from the One UI Home APK: the top-right button is "more_icon_button"; Recents has
    // "clear_all"; the drawer search box is "app_search_edit_text_container".
    private const val SEARCH_PILL = "app_search_edit_text_container"
    private val BUTTONS = setOf("more_icon_button", "clear_all", "moreoption")
    private const val SETTLE_MS = 100L
    private const val FOLDER_COLOR = "colorbackground"
    private const val FOLDER_BLUR = "blur_background"
    private const val FOLDER_STROKE = "stroke_background"
    private const val FOLDER_CARD = "folder_fr_view"
    private const val FOLDER_RADIUS_DP = 28f
    private const val POPUP_RADIUS_DP = 26f
    private const val FILL = 0x33808080
    private const val PLATE = 0xFF808080.toInt()

    private val watched = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val glassed = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val clear = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val ICON_VIEWS = setOf("IconViewImpl", "FolderIconViewImpl")
    private val shapes = WeakHashMap<View, GradientDrawable>()
    private val plates = WeakHashMap<View, GradientDrawable>()

    fun install(): Int {
        // Overflow menus ("Ordenar", "Configurações") are PopupWindows: glass their frame.
        val popups = listOf("showAsDropDown", "showAtLocation").sumOf { name ->
            android.widget.PopupWindow::class.java.hookAllAfter(name) { chain, _ ->
                val popup = chain.thisObject as? android.widget.PopupWindow ?: return@hookAllAfter
                val frame = popup.contentView?.rootView ?: return@hookAllAfter
                frame.post { popupFrame(frame) }
            }
        }
        // One UI Home resets render effects on its icons, which wiped the glass. Keep ours: drop
        // resets on icons we glass, unless the clock glass itself is the caller.
        val guard = runCatching {
            View::class.java.getDeclaredMethod("setRenderEffect", android.graphics.RenderEffect::class.java).intercept { chain ->
                val view = chain.thisObject as? View
                if (view != null && view in clear && !ClockEffectGuard.applying && GlassConfig.launcherActive) null else chain.proceed()
            }
        }.getOrNull()
        return (if (guard != null) 1 else 0) + popups + Activity::class.java.hookAllAfter("onPostResume") { chain, _ ->
            val activity = chain.thisObject as? Activity ?: return@hookAllAfter
            if (activity.packageName != PACKAGE && activity.packageName != FINDER) return@hookAllAfter
            ClockWallpaper.preferHome = true
            val decor = activity.window?.decorView ?: return@hookAllAfter
            if (!watched.add(decor)) return@hookAllAfter
            decor.viewTreeObserver.addOnGlobalLayoutListener { OneUiScan.later(decor) { scan(decor) } }
        }
    }

    private fun scan(view: View, inFinder: Boolean = false) {
        val name = view.javaClass.simpleName
        // Finder (the search screen) runs inside One UI Home: FinderSearchView and its siblings.
        val finder = inFinder || name.startsWith("Finder")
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
            // The launcher has no screen capture, so the card refracts the wallpaper like the icons.
            if (id == FOLDER_BLUR) clearPanel(view, folderRadius(view))
            // One UI 8.5 open folder: the card is folder_fr_view (a LayerDrawable, see launcher.tree).
            // It holds the folder's icons, so it gets the glass behind its content (the same as
            // the drawer buttons) rather than the clear glass, which would turn the icons to glass.
            if (id == FOLDER_CARD) glass(view, FOLDER_RADIUS_DP * view.resources.displayMetrics.density)
        }
        // Search panels and chips are rounded solid shapes; glass them like the folder card.
        if (view.isShown && view.width > 0 && (finder || view.context.packageName == FINDER)) finderPanel(view)
        // Diagnostics: what the folder card and the overflow menu are made of on this build.
        if (view.isShown && view.width > 0 && (name.contains("Folder") && name !in ICON_VIEWS || name.contains("Popup") || name.contains("Option"))) {
            OneUiLog.once("launcher.tree.$name") { tree(view, 0).joinToString() }
        }
        if (finder && !inFinder) OneUiLog.once("launcher.finder.$name") { tree(view.parent as? View ?: view, 0).joinToString() }
        // Icons: the same clear glass look without refraction, and not rebuilt while scrolling;
        // refracting every icon like the search pill lagged.
        if (name in ICON_VIEWS && view.isShown && view.width > 0) clearGlass(view, static = true)
        if (view is ViewGroup) for (i in 0 until view.childCount) scan(view.getChildAt(i), finder)
    }

    private fun tree(view: View, depth: Int): List<String> {
        val own = listOf("${"-".repeat(depth)}${view.javaClass.simpleName}#${idName(view)}:${view.background?.javaClass?.simpleName}")
        if (view !is ViewGroup || depth >= 4) return own
        return own + (0 until view.childCount).flatMap { tree(view.getChildAt(it), depth + 1) }
    }

    private fun popupFrame(frame: View) {
        // The popup window itself has no background (report: PopupDecorView bg=null); the dark
        // rounded card is the first view inside it with one, and it covered the glass. Glass that.
        val card = firstWithBackground(frame) ?: frame
        val radius = runCatching { SolidShapes.of(card.background)?.cornerRadius }.getOrNull()?.takeIf { it > 0f }
            ?: (POPUP_RADIUS_DP * frame.resources.displayMetrics.density)
        OneUiLog.once("launcher.popup.card") { "${card.javaClass.simpleName}#${idName(card)} ${card.width}x${card.height} bg=${card.background?.javaClass?.simpleName} r=$radius" }
        glass(card, radius)
    }

    private fun firstWithBackground(view: View): View? {
        if (view.background != null) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) firstWithBackground(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun finderPanel(view: View) {
        if (view in glassed) return glass(view, shapes[view]?.cornerRadius)
        val shape = SolidShapes.of(view.background)
        OneUiLog.once("finder.bg.${view.background?.javaClass?.simpleName}.${idName(view)}") {
            "${view.javaClass.simpleName} ${view.width}x${view.height} shape=${shape != null} r=${shape?.cornerRadius}"
        }
        // Square shapes are window and list backgrounds, not panels.
        val radius = runCatching { shape?.cornerRadius }.getOrNull() ?: return
        if (radius <= 0f) return
        glass(view, radius)
    }

    // Clear glass takes its shape from the view's alpha, so the card gets an opaque rounded plate.
    private fun clearPanel(view: View, radius: Float) {
        if (!GlassConfig.launcherActive) return
        val plate = plates.getOrPut(view) { GradientDrawable().apply { setColor(PLATE) } }.apply { cornerRadius = radius }
        if (view.background !== plate) view.background = plate
        OneUiLog.once("launcher.folder") { "${view.width}x${view.height} r=$radius" }
        clearGlass(view)
    }

    private fun clearGlass(view: View, static: Boolean = false) {
        if (!clear.add(view)) return
        OneUiLog.once("launcher.clear.${view.javaClass.simpleName}") { "${view.width}x${view.height} layer=${view.layerType} hw=${view.isHardwareAccelerated}" }
        LockscreenClockGlass.watch(view, SETTLE_MS, static) { GlassConfig.launcherActive }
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
    private fun idName(view: View): String? = OneUiScan.idName(view)?.lowercase()
}
