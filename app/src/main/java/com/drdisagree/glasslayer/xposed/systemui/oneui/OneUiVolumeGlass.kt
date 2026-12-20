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

    private val pills = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val cards = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun install(): Int {
        val row = HookEnv.findClass(ROW_VIEW) ?: return 0
        var hooks = 0
        hooks += row.hookAllAfter("initialize") { chain, _ -> update(chain.thisObject) }
        hooks += row.hookAllAfter("onChanged") { chain, _ -> update(chain.thisObject) }
        // Expanded panel (tap the arrow on the popup): the card is the first of the view or its
        // contents that has a background. ponytail: picked at runtime, no layout XML decoded.
        hooks += HookEnv.findClass(EXPAND_VIEW).hookAllAfter("onLayout") { chain, _ ->
            val expand = chain.thisObject as? View ?: return@hookAllAfter
            // The card's background is set after inflate; take the first large view that has one by now.
            val card = cardOf(expand, expand.width / 2) ?: return@hookAllAfter
            if (!cards.add(card)) return@hookAllAfter
            OneUiLog.once("volume.expand") { "card=${card.javaClass.name} bg=${card.background?.javaClass?.name}" }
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

    private fun cardOf(view: View, minWidth: Int): View? {
        if (view.background != null && view.width >= minWidth) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) cardOf(view.getChildAt(i), minWidth)?.let { return it }
        return null
    }

    private fun attachCard(card: View) {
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
}
