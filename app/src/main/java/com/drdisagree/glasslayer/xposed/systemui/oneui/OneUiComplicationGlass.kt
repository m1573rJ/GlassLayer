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
 * Lock screen widgets under the clock (the moon, weather and other complications). Each item of
 * KeyguardComplicationWidgetContainer gets a rounded glass plate; its own background is cleared.
 */
internal object OneUiComplicationGlass {

    private const val CONTAINER = "KeyguardComplicationWidgetContainer"
    private const val RADIUS_RATIO = 0.28f
    private const val FILL = 0x22FFFFFF

    private val shapes = WeakHashMap<View, GradientDrawable>()

    fun scan(view: View) {
        if (view.javaClass.simpleName == CONTAINER && view is ViewGroup) {
            OneUiLog.once("lock.complication") { names(view, 0).joinToString() }
            // Each item is a wide grid cell; only its icon (the moon) should get the plate.
            for (i in 0 until view.childCount) iconOf(view.getChildAt(i))?.let(::glass)
            return
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) scan(view.getChildAt(i))
    }

    private fun iconOf(view: View): View? {
        if (view is android.widget.ImageView) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) iconOf(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun glass(item: View) {
        if (item.width == 0 || shapes.containsKey(item)) return
        shape(item)
        // The moon's dark square is part of its image, so the glass rim is drawn on top of it.
        if (item is ViewGroup) item.setWillNotDraw(false)
        ViewGlassUnderlay.attach(item, PrefKeys.LOCKSCREEN_CLOCK, { GlassConfig.lockscreenClockActive }, { 1f }, source = ::shape, rimOnTop = true)
    }

    private fun shape(item: View): Drawable {
        val shape = shapes.getOrPut(item) { GradientDrawable().apply { setColor(FILL) } }
        shape.cornerRadius = minOf(item.width, item.height) * RADIUS_RATIO
        if (shape.bounds.width() != item.width || shape.bounds.height() != item.height) shape.setBounds(0, 0, item.width, item.height)
        return shape
    }

    private fun names(view: View, depth: Int): List<String> {
        val own = listOf("${"-".repeat(depth)}${view.javaClass.simpleName}")
        if (view !is ViewGroup || depth >= 5) return own
        return own + (0 until view.childCount).flatMap { names(view.getChildAt(it), depth + 1) }
    }
}
