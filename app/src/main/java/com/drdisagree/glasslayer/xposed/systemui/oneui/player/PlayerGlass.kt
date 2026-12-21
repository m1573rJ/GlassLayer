package com.drdisagree.glasslayer.xposed.systemui.oneui.player

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.WeakHashMap

/**
 * Real liquid glass (the live screen capture SystemUI has) behind the player's pill and card, in
 * place of the upstream blurred-cover imitation. Called from the Java [GlassMusicCardView].
 */
object PlayerGlass {

    private val shapes = WeakHashMap<View, GradientDrawable>()

    @JvmStatic
    fun attach(view: View, radius: () -> Float) {
        // A ViewGroup without a background skips draw(), where the glass is painted.
        view.setWillNotDraw(false)
        ViewGlassUnderlay.attach(
            view, PrefKeys.MEDIA, { GlassConfig.mediaActive }, { GlassConfig.mediaTint },
            source = { v -> shape(v, radius()) }
        )
    }

    private fun shape(view: View, radius: Float): Drawable {
        val shape = shapes.getOrPut(view) { GradientDrawable().apply { setColor(FILL) } }
        shape.cornerRadius = radius
        if (shape.bounds.width() != view.width || shape.bounds.height() != view.height) shape.setBounds(0, 0, view.width, view.height)
        return shape
    }

    private const val FILL = 0x33FFFFFF
}
