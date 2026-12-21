package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.field
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * Liquid glass for the One UI volume popup (hardware volume keys).
 *
 * The popup is View based: each stream is a VolumeRowView whose pill is the
 * `volume_seekbar_background` ViewGroup (field seekBarBackground). Samsung swaps that
 * background between initialize() and onChanged() (blur, reduce transparency, expanded
 * view), so we re-check after both and attach the shared view glass to whatever pill is
 * currently shown.
 */
object OneUiVolumeGlass {

    private const val ROW_VIEW = "${SystemUiModule.PACKAGE}.volume.view.VolumeRowView"
    private const val BACKGROUND_FIELD = "seekBarBackground"
    private const val EXPAND_VIEW = "${SystemUiModule.PACKAGE}.volume.view.expand.VolumePanelExpandView"

    private const val CARD_ID = "volume_panel_expand_view_background"
    private const val BLUR_ID = "volume_panel_expand_blur"
    private const val CARD_SMOKE = 0x661C1C1E

    private val pills = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val cards = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun install(): Int {
        val row = HookEnv.findClass(ROW_VIEW) ?: return 0
        var hooks = 0
        hooks += row.hookAllAfter("initialize") { chain, _ -> update(chain.thisObject) }
        hooks += row.hookAllAfter("onChanged") { chain, _ -> update(chain.thisObject) }
        // Expanded panel (tap the arrow on the popup). The view declares no onLayout, so hook
        // onFinishInflate and take the card by its id; the blur image on top of it would hide the glass.
        hooks += HookEnv.findClass(EXPAND_VIEW).hookAllAfter("onFinishInflate") { chain, _ ->
            val expand = chain.thisObject as? View ?: return@hookAllAfter
            val card = byName(expand, CARD_ID)
            OneUiLog.once("volume.expand") { "card=${card?.javaClass?.name} bg=${card?.background?.javaClass?.name}" }
            if (card == null || !cards.add(card)) return@hookAllAfter
            attachCard(card)
        }
        return hooks
    }

    fun refresh() {
        pills.toList().forEach { pill ->
            if (GlassConfig.volumeActive) attach(pill) else ViewGlassUnderlay.detach(pill)
        }
        cards.toList().forEach { card ->
            if (GlassConfig.volumePanelActive) attachCard(card) else ViewGlassUnderlay.detach(card)
        }
    }

    private fun byName(root: View, name: String): View? = OneUiScan.byId(root, name, SystemUiModule.PACKAGE)

    private fun attachCard(card: View) {
        if (GlassConfig.volumePanelActive) card.post { dropSamsungBlur(card) }
        // Samsung shows the frosted blur layer again on every open, so empty it rather than hide it.
        (byName(card, BLUR_ID) as? android.widget.ImageView)?.let { blur ->
            val active = GlassConfig.volumePanelActive
            blur.imageAlpha = if (active) 0 else 255
            blur.background?.alpha = if (active) 0 else 255
        }
        // With Samsung's blur gone the card was nearly clear and the sliders hard to read: give
        // its shape a dark smoke, the way the iOS volume sheet sits on a darker glass.
        if (GlassConfig.volumePanelActive) (card.background?.mutate() as? android.graphics.drawable.GradientDrawable)?.setColor(CARD_SMOKE)
        ViewGlassUnderlay.attach(card, PrefKeys.VOLUME_PANEL, { GlassConfig.volumePanelActive }, { GlassConfig.volumePanelTint })
    }

    private fun update(row: Any?) {
        val pill = row.field(BACKGROUND_FIELD) as? View ?: return
        pills.add(pill)
        // Expanded/dual mode removes the pill background; glass with no shape would be a hard rect.
        if (!GlassConfig.volumeActive || pill.background == null) {
            if (ViewGlassUnderlay.isAttached(pill)) ViewGlassUnderlay.detach(pill)
            return
        }
        attach(pill)
    }

    private fun attach(pill: View) {
        if (pill.background == null) return
        OneUiLog.once("volume.pill") { "bg=${pill.background.javaClass.name}" }
        val ref = WeakReference(pill)
        ViewGlassUnderlay.attach(
            pill,
            PrefKeys.VOLUME,
            { GlassConfig.volumeActive && ref.get()?.background != null },
            { GlassConfig.volumeTint }
        )
    }

    // The grey frost is Samsung's own blur: view blur (SemBlurInfo) on the card or its parents, or a
    // window blur behind the panel. Turn both off so only our glass is left.
    private fun dropSamsungBlur(card: View) {
        val blurInfo = runCatching { Class.forName("android.view.SemBlurInfo") }.getOrNull()
        var view: View? = card
        while (view != null) {
            if (blurInfo != null) runCatching { view.javaClass.getMethod("semSetBlurInfo", blurInfo).invoke(view, null) }
            view = view.parent as? View
        }
        val root = card.rootView
        val lp = root.layoutParams as? android.view.WindowManager.LayoutParams ?: return
        val blurred = lp.flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND != 0 || lp.blurBehindRadius > 0
        OneUiLog.once("volume.blur") { "windowBlur=$blurred radius=${lp.blurBehindRadius} rootBg=${root.background?.javaClass?.simpleName}" }
        if (!blurred) return
        lp.flags = lp.flags and android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
        lp.blurBehindRadius = 0
        runCatching { root.context.getSystemService(android.view.WindowManager::class.java).updateViewLayout(root, lp) }
    }
}
