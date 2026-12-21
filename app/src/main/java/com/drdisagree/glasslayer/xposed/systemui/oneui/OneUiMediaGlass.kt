package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.field
import com.drdisagree.glasslayer.xposed.hook.Guard
import com.drdisagree.glasslayer.xposed.hook.intercept
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.Collections
import java.util.WeakHashMap

/**
 * Glass for the One UI media card in the notification panel ("Notificações ao vivo").
 *
 * Samsung builds it with SecPlayerViewHolder, not AOSP's MediaControlPanel, so the stock media
 * hook never sees it. The card (playerView, a QSMediaCornerRoundedView) only clips to a rounded
 * rect and fills itself with the album art; we glass the card and fade the art so the glass shows,
 * as iOS does.
 */
object OneUiMediaGlass {

    private const val HOLDER = "${SystemUiModule.PACKAGE}.media.SecPlayerViewHolder"
    private const val ART_ALPHA = 0.4f
    private const val FALLBACK_RADIUS_DP = 26f
    private val faded = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    private val cards = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val arts = WeakHashMap<View, View>()
    private val shapes = WeakHashMap<View, GradientDrawable>()

    fun install(): Int = HookEnv.findClass(HOLDER)?.declaredConstructors?.count { constructor ->
        constructor.intercept { chain ->
            val result = chain.proceed()
            Guard.run("OneUiMediaGlass.card", Unit) { onHolder(chain.thisObject) }
            result
        } != null
    } ?: 0

    private fun onHolder(holder: Any?) {
        val card = holder.field("playerView") as? View ?: return
        val art = holder.field("albumView") as? View
        OneUiLog.once("flags") {
            "media=${GlassConfig.mediaActive} volPanel=${GlassConfig.volumePanelActive} clock=${GlassConfig.lockscreenClockActive} notif=${GlassConfig.notificationsActive} footer=${GlassConfig.footerActive}"
        }
        OneUiLog.once("media.card") { "card=${card.javaClass.name} art=${art?.javaClass?.name}" }
        if (!cards.add(card)) return
        art?.let { arts[card] = it }
        apply(card)
    }

    fun refresh() = cards.toList().forEach(::apply)

    private fun apply(card: View) {
        // The card is built when SystemUI starts, often before the glass is available, so it is
        // always attached and the switch is checked each frame: the glass by its own predicate,
        // the art fade here (Samsung animates the art view's alpha, so the image itself is faded).
        ViewGlassUnderlay.attach(card, PrefKeys.MEDIA, { GlassConfig.mediaActive }, { GlassConfig.mediaTint }, source = ::shape)
        if (faded.add(card)) {
            card.viewTreeObserver.addOnPreDrawListener {
                val alpha = if (GlassConfig.mediaActive) (ART_ALPHA * 255).toInt() else 255
                (arts[card] as? android.widget.ImageView)?.imageAlpha = alpha
                // The report showed the art still at full strength: One UI draws it (or a copy) in
                // another full-size image of the card too, so fade every card-wide image.
                fadeWide(card, card, alpha, 0)
                true
            }
            card.post { OneUiLog.once("media.tree") { tree(card, 0).joinToString() } }
        }
    }

    private fun fadeWide(card: View, view: View, alpha: Int, depth: Int) {
        if (view is android.widget.ImageView && view !== card && view.width >= card.width / 2) view.imageAlpha = alpha
        if (view is android.view.ViewGroup && depth < 4) for (i in 0 until view.childCount) fadeWide(card, view.getChildAt(i), alpha, depth + 1)
    }

    private fun tree(view: View, depth: Int): List<String> {
        val own = listOf("${"-".repeat(depth)}${view.javaClass.simpleName}#${OneUiScan.idName(view)}:${view.width}x${view.height}:${view.background?.javaClass?.simpleName}")
        if (view !is android.view.ViewGroup || depth >= 4) return own
        return own + (0 until view.childCount).flatMap { tree(view.getChildAt(it), depth + 1) }
    }

    private fun shape(card: View): Drawable {
        val radius = (card.field("mRadius") as? Int)?.toFloat() ?: (FALLBACK_RADIUS_DP * card.resources.displayMetrics.density)
        val shape = shapes.getOrPut(card) { GradientDrawable().apply { setColor(0x33FFFFFF) } }
        shape.cornerRadius = radius
        if (shape.bounds.width() != card.width || shape.bounds.height() != card.height) shape.setBounds(0, 0, card.width, card.height)
        return shape
    }
}
