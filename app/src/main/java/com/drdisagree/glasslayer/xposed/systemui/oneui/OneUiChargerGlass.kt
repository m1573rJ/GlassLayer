package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.WeakHashMap

/**
 * The charging pill in the lock screen Now Bar (ChargerNowBarView). Its track and green fill are a
 * Lottie animation filling the view; the view itself gets a glass capsule and the Lottie is made
 * see-through so the glass shows under the track. Follows the Charging ripple switch.
 */
object OneUiChargerGlass {

    private const val VIEW = "${SystemUiModule.PACKAGE}.power.view.ChargerNowBarView"
    private const val PROGRESS_ID = "battery_progressbar"
    private const val PROGRESS_ALPHA = 0.55f
    private const val FILL = 0x22FFFFFF

    private val shapes = WeakHashMap<View, GradientDrawable>()

    fun install(): Int = HookEnv.findClass(VIEW).hookAllAfter("onAttachedToWindow") { chain, _ ->
        val pill = chain.thisObject as? ViewGroup ?: return@hookAllAfter
        val id = pill.resources.getIdentifier(PROGRESS_ID, "id", SystemUiModule.PACKAGE)
        val progress = if (id == 0) null else pill.findViewById<View>(id)
        pill.post { OneUiLog.once("charger") { "${pill.width}x${pill.height} progress=${progress?.javaClass?.simpleName}" } }
        val active = GlassConfig.chargingRippleActive
        progress?.alpha = if (active) PROGRESS_ALPHA else 1f
        if (shapes.containsKey(pill)) return@hookAllAfter
        shapes[pill] = GradientDrawable().apply { setColor(FILL) }
        pill.setWillNotDraw(false)
        ViewGlassUnderlay.attach(pill, PrefKeys.CHARGING_RIPPLE, { GlassConfig.chargingRippleActive }, { 1f }, source = ::shape)
    }

    private fun shape(pill: View): Drawable {
        val shape = shapes.getValue(pill)
        shape.cornerRadius = pill.height / 2f
        if (shape.bounds.width() != pill.width || shape.bounds.height() != pill.height) shape.setBounds(0, 0, pill.width, pill.height)
        return shape
    }
}
