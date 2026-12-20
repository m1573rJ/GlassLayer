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
    private val attached = java.util.Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun scan(view: View) {
        val name = view.javaClass.simpleName
        if (name.startsWith(CARD_PREFIX) && name.endsWith(CARD_SUFFIX) && view is ViewGroup) {
            glass(view)
            return
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) scan(view.getChildAt(i))
    }

    private fun glass(card: ViewGroup) {
        OneUiLog.once("lock.nowbar") {
            "card=${card.javaClass.name} bg=${card.background?.javaClass?.simpleName} tint=${card.backgroundTintList != null} kids=${(0 until card.childCount).joinToString { card.getChildAt(it).javaClass.simpleName }}"
        }
        val active = GlassConfig.mediaActive
        fadeGradient(card, if (active) 0f else 1f)
        // The olive is a CardView child's card colour, tinted from the album art.
        (0 until card.childCount).map(card::getChildAt).filter { active && it.javaClass.simpleName == "CardView" }.forEach { inner ->
            val result = runCatching {
                inner.javaClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType)
                    .invoke(inner, android.graphics.Color.TRANSPARENT)
            }
            OneUiLog.once("lock.nowbar.card") { "cleared=${result.isSuccess} err=${result.exceptionOrNull()?.javaClass?.simpleName} bg=${inner.background?.javaClass?.simpleName}" }
        }
        // The olive fill is the card's own background, tinted from the album art; it sits over the
        // glass, so make it our light capsule (Samsung re-tints it, so check on every scan).
        if (active) {
            val shape = shape(card)
            if (card.background !== shape) card.background = shape
            if (card.backgroundTintList != null) card.backgroundTintList = null
        }
        if (!attached.add(card)) return
        card.setWillNotDraw(false)
        ViewGlassUnderlay.attach(card, PrefKeys.MEDIA, { GlassConfig.mediaActive }, { 1f }, source = { v ->
            OneUiLog.once("lock.nowbar.draw") { "${v.width}x${v.height} hw=${v.isHardwareAccelerated} layer=${v.layerType}" }
            shape(v)
        })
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
