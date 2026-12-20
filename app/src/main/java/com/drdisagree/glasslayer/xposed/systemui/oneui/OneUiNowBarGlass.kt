package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.WeakHashMap

/**
 * The Now Bar pills on the lock screen (media and the other cards). They live in the AOD plugin,
 * whose classes SystemUI's loader can't hook, so we find them by class name while scanning the
 * keyguard tree, fade Samsung's colour gradient and glass the pill.
 */
internal object OneUiNowBarGlass {

    private const val CARD_SUFFIX = "CardView"
    private const val CARD_PREFIX = "NowBar"
    private const val GRADIENT = "CardGradientView"
    private const val FILL = 0x33FFFFFF

    private val shapes = WeakHashMap<View, GradientDrawable>()

    fun scan(view: View) {
        val name = view.javaClass.simpleName
        if (name.startsWith(CARD_PREFIX) && name.endsWith(CARD_SUFFIX) && view is ViewGroup) {
            glass(view)
            return
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) scan(view.getChildAt(i))
    }

    private fun glass(card: ViewGroup) {
        val active = GlassConfig.lockscreenNotificationsActive
        fadeGradient(card, if (active) 0f else 1f)
        if (shapes.containsKey(card)) return
        shape(card)
        OneUiLog.once("lock.nowbar") { "card=${card.javaClass.name}" }
        card.setWillNotDraw(false)
        ViewGlassUnderlay.attach(card, PrefKeys.LOCKSCREEN_NOTIFICATIONS, { GlassConfig.lockscreenNotificationsActive }, { 1f }, source = ::shape)
    }

    private fun fadeGradient(view: View, alpha: Float) {
        if (view.javaClass.simpleName.endsWith(GRADIENT)) view.alpha = alpha
        if (view is ViewGroup) for (i in 0 until view.childCount) fadeGradient(view.getChildAt(i), alpha)
    }

    private fun shape(card: View): Drawable {
        val shape = shapes.getOrPut(card) { GradientDrawable().apply { setColor(FILL) } }
        shape.cornerRadius = card.height / 2f
        if (shape.bounds.width() != card.width || shape.bounds.height() != card.height) shape.setBounds(0, 0, card.width, card.height)
        return shape
    }
}
