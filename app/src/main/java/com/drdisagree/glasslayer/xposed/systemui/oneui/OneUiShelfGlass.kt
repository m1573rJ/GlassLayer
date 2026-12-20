package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.GradientDrawable
import android.view.View
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SolidShapes
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.Collections
import java.util.WeakHashMap

/**
 * "Config. notificação" and "Apagar" under the notifications. One UI puts them in its own
 * NotificationShelf (sec_status_bar_notification_shelf), not in AOSP's FooterView, and paints
 * their pill in code, so we swap in a light capsule on every layout and glass it.
 */
object OneUiShelfGlass {

    private const val SHELF = "${SystemUiModule.PACKAGE}.statusbar.NotificationShelf"
    private val BUTTON_IDS = listOf("noti_setting", "clear_all")
    private const val FILL = 0x33808080

    private val attached = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun install(): Int = HookEnv.findClass(SHELF).hookAllAfter("onFinishInflate") { chain, _ ->
        val shelf = chain.thisObject as? View ?: return@hookAllAfter
        BUTTON_IDS.forEach { name ->
            val id = shelf.resources.getIdentifier(name, "id", SystemUiModule.PACKAGE)
            val button = if (id == 0) null else shelf.findViewById<View>(id)
            OneUiLog.once("shelf.$name") { "view=${button?.javaClass?.name} bg=${button?.background?.javaClass?.name}" }
            button?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> glass(v) }
            // Samsung swaps the pill back without a layout pass; recheck before each frame.
            button?.viewTreeObserver?.addOnPreDrawListener {
                glass(button)
                true
            }
        }
    }

    private fun glass(button: View) {
        if (!GlassConfig.notificationsActive || button.height == 0) return
        val bg = button.background
        if (bg == null || SolidShapes.of(bg) == null || bg.colorFilter != null) {
            button.background = GradientDrawable().apply { cornerRadius = button.height / 2f; setColor(FILL) }
        }
        if (!attached.add(button)) return
        ViewGlassUnderlay.attach(
            button,
            PrefKeys.NOTIFICATIONS,
            { GlassConfig.notificationsActive },
            { GlassConfig.notificationFooterTint }
        )
    }
}
