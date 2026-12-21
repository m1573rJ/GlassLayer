package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.ClockViews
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
    private const val TIME_AREA = "common_time_area"
    private const val CLOCK_WINDOW = "FaceWidget"
    private const val SHORTCUT_BLUR_WINDOW = "LockscreenShortcutBlur"
    private const val DATE_BLOCK = "common_time_date_container"
    private val SIDE_KEYS = listOf("delete_button", "emergency_call_button_flex")
    private const val ENTER_KEY = "key_enter_text"

    private val ovals = WeakHashMap<View, GradientDrawable>()
    private val clocks = WeakHashMap<View, Boolean>()

    fun install(): Int {
        var hooks = 0
        hooks += HookEnv.findClass(SHORTCUT).hookAllAfter("onLayout") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            OneUiLog.once("lock.shortcut") { "paints=${circlePaints(view).map { it.first }}" }
            // Samsung paints its own circle in onDraw over the glass; hide that paint, keep the icon.
            if (GlassConfig.lockscreenShortcutsActive) circlePaints(view).forEach { it.second.alpha = 0 }
            ViewGlassUnderlay.attach(
                view, PrefKeys.LOCKSCREEN_SHORTCUTS, { GlassConfig.lockscreenShortcutsActive }, { GlassConfig.lockscreenShortcutTint },
                source = ::oval
            )
        }
        // Samsung paints each PIN key with an opaque circle image that would cover the glass, and the
        // OK key is a plain TextView (key_enter_text) beside them. Both get a circle shape the glass can tint.
        listOf("onLayout", "updateViewStyle").forEach { method ->
            hooks += HookEnv.findClass(PIN_KEY).hookAllAfter(method) { chain, _ ->
                val view = chain.thisObject as? View ?: return@hookAllAfter
                OneUiLog.once("lock.pin") { "via=$method bg=${view.background?.javaClass?.name}" }
                glassKey(view)
                (view.parent as? ViewGroup)?.let(::enterKeyOf)?.let {
                    OneUiLog.once("lock.enter")
                    glassKey(it)
                }
                // Back and emergency keep the stock bouncer glass, which looks different; match the digits.
                SIDE_KEYS.forEach { name ->
                    val id = view.resources.getIdentifier(name, "id", SystemUiModule.PACKAGE)
                    val key = view.rootView.findViewById<View>(id)?.takeIf { id != 0 && it.width > 0 } ?: return@forEach
                    if (key.width > key.height * 13 / 10) glassPill(key) else glassKey(key)
                }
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
            container.viewTreeObserver.addOnGlobalLayoutListener { OneUiScan.later(container) {
                // The expanded clock (tap the clock) is a second clock view outside the face widget,
                // so look across the whole keyguard window.
                scanClocks(container.rootView)
                OneUiNowBarGlass.scan(container.rootView)
                OneUiComplicationGlass.scan(container)
                // Diagnostic for the moon/weather widgets: what the face widget area is made of.
                if (container.width > 0) OneUiLog.once("lock.widgets") { widgetNames(container, 0).joinToString() } }
            }
        }
        // The expanded clock (tap the lock screen clock) lives in a window of its own. Watch every
        // SystemUI window for clocks and log each window's title once, so the right one shows up.
        hooks += HookEnv.findClass("android.view.WindowManagerGlobal").hookAllAfter("addView") { chain, _ ->
            val root = chain.args.getOrNull(0) as? View ?: return@hookAllAfter
            val title = (chain.args.getOrNull(1) as? android.view.WindowManager.LayoutParams)?.title?.toString() ?: "?"
            // Reports showed the expanded clock in "FaceWidgetDashBoard"; skip the other windows
            // (shade, volume, status bar...) so they aren't walked on every layout.
            // Samsung's frosted circles behind the shortcuts live in their own window; the glass replaces them.
            if (title.contains(SHORTCUT_BLUR_WINDOW)) {
                root.viewTreeObserver.addOnPreDrawListener { root.alpha = if (GlassConfig.lockscreenShortcutsActive) 0f else 1f; true }
                OneUiLog.once("lock.shortcut.blur") { "root=${root.javaClass.simpleName}" }
            }
            if (!title.contains(CLOCK_WINDOW, ignoreCase = true)) return@hookAllAfter
            root.viewTreeObserver.addOnGlobalLayoutListener { OneUiScan.later(root) {
                val before = clocks.size
                scanClocks(root)
                if (clocks.size > before) OneUiLog.once("lock.clock.window.$title") { "root=${root.javaClass.simpleName}" } }
            }
            OneUiLog.once("window.$title") { "root=${root.javaClass.simpleName}" }
        }
        return hooks
    }

    private fun circlePaints(view: View): List<Pair<String, android.graphics.Paint>> =
        generateSequence<Class<*>>(view.javaClass) { it.superclass }.takeWhile { it != View::class.java }
            .flatMap { it.declaredFields.asSequence() }
            .filter { it.type == android.graphics.Paint::class.java && it.name.contains("circle", ignoreCase = true) }
            .mapNotNull { f -> runCatching { f.isAccessible = true; (f.get(view) as? android.graphics.Paint)?.let { f.name to it } }.getOrNull() }
            .toList()

    // Wide keys (a text "Emergency call") get a capsule instead of a stretched oval.
    private fun glassPill(view: View) {
        if (!GlassConfig.bouncerActive) return
        if (view.background !is GradientDrawable || (view.background as GradientDrawable).shape != GradientDrawable.RECTANGLE) {
            view.background = GradientDrawable().apply { cornerRadius = view.height / 2f; setColor(FILL) }
        }
        ViewGlassUnderlay.attach(view, PrefKeys.BOUNCER, { GlassConfig.bouncerActive }, { GlassConfig.bouncerTint })
        ViewGlassUnderlay.attachPress(view) { GlassConfig.bouncerActive }
    }

    private fun glassKey(view: View) {
        if (!GlassConfig.bouncerActive) return
        val oval = oval(view)
        if (view.background !== oval) view.background = oval
        ViewGlassUnderlay.attach(view, PrefKeys.BOUNCER, { GlassConfig.bouncerActive }, { GlassConfig.bouncerTint })
        // Replacing Samsung's background drops its press ripple; the shared press highlight stands in.
        ViewGlassUnderlay.attachPress(view) { GlassConfig.bouncerActive }
        // The press highlight grows a few dp past the key; let the row and keypad draw it uncut.
        generateSequence(view.parent as? ViewGroup) { it.parent as? ViewGroup }.take(2).forEach { it.clipChildren = false }
    }

    private fun enterKeyOf(row: ViewGroup): View? = (0 until row.childCount).map(row::getChildAt).firstOrNull {
        it.id != View.NO_ID && runCatching { it.resources.getResourceEntryName(it.id) }.getOrNull() == ENTER_KEY
    }

    private fun scanClocks(view: View) {
        if (isClock(view)) {
            clocks[view] = true
            OneUiLog.once("lock.clock") { "view=${view.javaClass.name}" }
            // Digits are empty when the plugin first attaches, so keep looking; already-watched views are skipped.
            // The digits sit under "common_time_date_container", whose "date" makes the stock
            // detector skip the whole subtree; start it at the time row instead.
            // Glass the whole time-and-date block as one face: Samsung animates the digits and resets
            // their render effects (the glass flashed for half a second), but leaves the parent alone.
            val time = timeAreaOf(view) ?: view
            LockscreenClockGlass.watch(time)
            // The date row gets its own face: the glass edge is sized from each face's height, and
            // one face for the whole block made the edge wider than the small letters (they only
            // looked transparent).
            (byName(view, DATE_BLOCK) as? ViewGroup)?.let { block ->
                for (i in 0 until block.childCount) {
                    val row = block.getChildAt(i)
                    if (row !== time && !contains(row, time)) LockscreenClockGlass.watch(row)
                }
            }
            logClock(time)
            return
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) scanClocks(view.getChildAt(i))
    }

    // Report what the clock detector sees, once digits are there, so a miss can be fixed from a report.
    private fun logClock(clock: View) {
        val texts = mutableListOf<TextView>()
        fun walk(v: View) {
            if (v is TextView) texts += v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(clock)
        if (texts.none { !it.text.isNullOrBlank() }) return
        val found = mutableListOf<View>().also { ClockViews.collect(clock, it) }
        OneUiLog.once("lock.clock.scan") {
            "found=${found.size} texts=" + texts.take(8).joinToString { "${it.javaClass.simpleName}:'${it.text}'" }
        }
    }

    private fun widgetNames(view: View, depth: Int): List<String> {
        val own = listOf("${"-".repeat(depth)}${view.javaClass.simpleName}")
        if (view !is ViewGroup || depth >= 4) return own
        return own + (0 until view.childCount).flatMap { widgetNames(view.getChildAt(it), depth + 1) }
    }

    private fun timeAreaOf(view: View): View? = byName(view, TIME_AREA)

    private fun contains(parent: View, child: View): Boolean {
        var v: View? = child
        while (v != null) {
            if (v === parent) return true
            v = v.parent as? View
        }
        return false
    }

    private fun byName(view: View, target: String): View? {
        val name = if (view.id == View.NO_ID) null else runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
        if (name == target) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) byName(view.getChildAt(i), target)?.let { return it }
        return null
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
        // As a background the view sizes it; as a source (shortcuts) we size it ourselves.
        if (view.background !== oval) {
            val size = minOf(view.width, view.height)
            val left = (view.width - size) / 2
            val top = (view.height - size) / 2
            if (oval.bounds.width() != size || oval.bounds.left != left) oval.setBounds(left, top, left + size, top + size)
        }
        return oval
    }
}
