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
        val active = GlassConfig.mediaActive
        // Samsung animates the art view's alpha, so fade the image itself instead.
        (arts[card] as? android.widget.ImageView)?.imageAlpha = if (active) (ART_ALPHA * 255).toInt() else 255
        if (!active) {
            ViewGlassUnderlay.detach(card)
            return
        }
        ViewGlassUnderlay.attach(card, PrefKeys.MEDIA, { GlassConfig.mediaActive }, { GlassConfig.mediaTint }, source = ::shape)
    }

    private fun shape(card: View): Drawable {
        val radius = (card.field("mRadius") as? Int)?.toFloat() ?: (FALLBACK_RADIUS_DP * card.resources.displayMetrics.density)
        val shape = shapes.getOrPut(card) { GradientDrawable().apply { setColor(0x33FFFFFF) } }
        shape.cornerRadius = radius
        if (shape.bounds.width() != card.width || shape.bounds.height() != card.height) shape.setBounds(0, 0, card.width, card.height)
        return shape
    }
}
