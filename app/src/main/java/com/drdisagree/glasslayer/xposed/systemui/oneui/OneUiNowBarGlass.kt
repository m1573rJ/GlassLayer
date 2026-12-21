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
    // Media only: the charging card grows from the pill inside a much larger view, so a glass
    // plate on its bounds became a giant capsule around the battery pill.
    private const val CARD_PREFIX = "NowBarMedia"
    private const val GRADIENT = "CardGradientView"
    private const val LIGHTING = "MediaLightingView"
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
        if (active) {
            clearCards(card)
            val shape = shape(card)
            if (card.background !== shape) card.background = shape
            if (card.backgroundTintList != null) card.backgroundTintList = null
        }
        if (!attached.add(card)) return
        // Samsung repaints the card from each new album art after we clear it, so clear it again
        // right before every frame (one reflective call per frame, lock screen only).
        card.viewTreeObserver.addOnPreDrawListener {
            if (GlassConfig.mediaActive) {
                clearCards(card)
                // Samsung animates the glow's alpha back in; fade it again before each frame.
                fadeGradient(card, 0f)
            }
            true
        }
        OneUiLog.once("lock.nowbar.tree") { tree(card, 0).joinToString() }
        card.setWillNotDraw(false)
        ViewGlassUnderlay.attach(card, PrefKeys.MEDIA, { GlassConfig.mediaActive }, { 1f }, source = { v ->
            OneUiLog.once("lock.nowbar.draw") { "${v.width}x${v.height} hw=${v.isHardwareAccelerated} layer=${v.layerType}" }
            shape(v)
        })
    }

    private fun tree(view: View, depth: Int): List<String> {
        val own = listOf("${"-".repeat(depth)}${view.javaClass.simpleName}")
        if (view !is ViewGroup || depth >= 4) return own
        return own + (0 until view.childCount).flatMap { tree(view.getChildAt(it), depth + 1) }
    }

    private fun cardViews(view: View, depth: Int = 0): List<View> {
        if (view.javaClass.simpleName == "CardView") return listOf(view)
        if (view !is ViewGroup || depth >= 4) return emptyList()
        return (0 until view.childCount).flatMap { cardViews(view.getChildAt(it), depth + 1) }
    }

    private fun cardRadius(card: View): Float? =
        (card as? ViewGroup)?.let { cardViews(it).firstOrNull() }
            ?.let { runCatching { it.javaClass.getMethod("getRadius").invoke(it) as? Float }.getOrNull() }
            ?.takeIf { it > 0f }

    // The expanded player nests its CardViews deeper than the pill does.
    private fun clearCards(card: ViewGroup) {
        (0 until card.childCount).flatMap { cardViews(card.getChildAt(it)) }.forEach { inner ->
            val current = runCatching {
                (inner.javaClass.getMethod("getCardBackgroundColor").invoke(inner) as? android.content.res.ColorStateList)?.defaultColor
            }.getOrNull()
            if (current == android.graphics.Color.TRANSPARENT) return@forEach
            val result = runCatching {
                inner.javaClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType)
                    .invoke(inner, android.graphics.Color.TRANSPARENT)
            }
            OneUiLog.once("lock.nowbar.card") { "cleared=${result.isSuccess} err=${result.exceptionOrNull()?.javaClass?.simpleName} bg=${inner.background?.javaClass?.simpleName}" }
        }
    }

    private fun fadeGradient(view: View, alpha: Float) {
        // MediaLightingView is the album-art colour glow behind the media pill (name found in
        // teamallgit/ColorOS-MusicPlayer-OneUI, which hides it for its own frosted card).
        val name = view.javaClass.simpleName
        if (name.endsWith(GRADIENT) || name == LIGHTING) view.alpha = alpha
        // The pill's colour can also be a full-bleed, blurred copy of the album art behind the
        // content; the small round cover is left alone.
        val parent = view.parent as? View
        if (view is android.widget.ImageView && parent != null && parent.width > 0 &&
            view.width >= parent.width * 9 / 10 && view.height >= parent.height * 9 / 10
        ) view.alpha = alpha
        if (view is ViewGroup) for (i in 0 until view.childCount) fadeGradient(view.getChildAt(i), alpha)
    }

    private fun shape(card: View): Drawable {
        val shape = shapes.getOrPut(card) { GradientDrawable().apply { setColor(FILL) } }
        // A capsule only while the card is a pill; the expanded player is a tall card, so use the
        // CardView's own corner radius there (a capsule turned it into a giant oval).
        shape.cornerRadius = minOf(card.height / 2f, cardRadius(card) ?: card.height / 2f)
        if (shape.bounds.width() != card.width || shape.bounds.height() != card.height) shape.setBounds(0, 0, card.width, card.height)
        return shape
    }
}
