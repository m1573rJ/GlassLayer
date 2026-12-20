package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.view.View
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

    private val pills = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun install(): Int {
        val row = HookEnv.findClass(ROW_VIEW) ?: return 0
        var hooks = 0
        hooks += row.hookAllAfter("initialize") { chain, _ -> update(chain.thisObject) }
        hooks += row.hookAllAfter("onChanged") { chain, _ -> update(chain.thisObject) }
        return hooks
    }

    fun refresh() {
        pills.toList().forEach { pill ->
            if (GlassConfig.volumeActive) attach(pill) else ViewGlassUnderlay.detach(pill)
        }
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
        val ref = WeakReference(pill)
        ViewGlassUnderlay.attach(
            pill,
            PrefKeys.VOLUME,
            { GlassConfig.volumeActive && ref.get()?.background != null },
            { GlassConfig.volumeTint }
        )
    }
}
