package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.compose.ComposeModifiers
import com.drdisagree.glasslayer.xposed.compose.ComposeToolkit
import com.drdisagree.glasslayer.xposed.glass.ComposeLiquidGlass
import com.drdisagree.glasslayer.xposed.hook.Guard
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.hookAllAfter
import com.drdisagree.glasslayer.xposed.hook.hookMatching
import com.drdisagree.glasslayer.xposed.hook.proceedWithArgs
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import com.drdisagree.glasslayer.xposed.systemui.ViewGlassUnderlay
import java.util.WeakHashMap

/**
 * Round glass behind the quick panel header buttons (edit, power, settings), like the round
 * controls in iOS Control Center. The buttons are plain FrameLayout/RelativeLayout views with no
 * background, so they get a centred circle as the glass shape and are told to draw.
 */
object OneUiHeaderGlass {

    private const val BUTTONS = "${SystemUiModule.PACKAGE}.qs.buttons"
    private val CLASSES = listOf("QSEditButton", "QSPowerButton", "QSSettingsButton", "QSMumButton")
    private const val FILL = 0x33FFFFFF

    private val ovals = WeakHashMap<View, GradientDrawable>()

    // One UI 8.5 draws the header in Compose: SecQuickSettingHeaderKt.HeaderButton (edit, power,
    // settings) and MumHeaderButton. Inside one, the first clickable modifier is the button; a
    // circle of glass is drawn behind it.
    private const val HEADER_KT = "${SystemUiModule.PACKAGE}.samsung.quicksetting.ui.panel.SecQuickSettingHeaderKt"
    private const val CLICKABLE_KT = "androidx.compose.foundation.ClickableKt"
    private const val CIRCLE_SCALE = 0.78f
    private var depth = 0
    private var applied = false

    fun install(): Int = installViews() + installCompose()

    private fun installCompose(): Int {
        var hooks = HookEnv.findClass(HEADER_KT).hookMatching(Regex("(Mum)?HeaderButton")) { chain ->
            OneUiLog.once("qs.header.compose")
            depth++
            val outer = applied
            applied = false
            try { chain.proceed() } finally { depth--; applied = outer }
        }
        hooks += HookEnv.findClass(CLICKABLE_KT).hookMatching(Regex("(combinedC|c)lickable.*")) { chain ->
            val circle = ComposeToolkit.circleShape
            if (depth <= 0 || applied || circle == null || chain.args.firstOrNull() == null) return@hookMatching chain.proceed()
            applied = true
            chain.proceedWithArgs { values ->
                val drawer = ComposeModifiers.proxy("OneUiHeaderGlass.draw") { scope -> draw(scope, circle) }
                drawer?.let { ComposeModifiers.drawBehind(values[0]!!, it) }?.let { values[0] = it }
            }
        }
        return hooks
    }

    private fun draw(drawScope: Any, shape: Any) {
        if (!GlassConfig.footerActive) return
        val surface = GlassConfig.surface(PrefKeys.FOOTER)
        Guard.run("OneUiHeaderGlass.compose", Unit) {
            // The clickable area is the touch target, larger than the button; a circle that big ran
            // into the notification panel. Glass a centred circle of the icon's own size instead.
            val packed = ComposeToolkit.drawSize(drawScope) ?: return@run
            val w = Float.fromBits((packed ushr 32).toInt())
            val h = Float.fromBits(packed.toInt())
            val d = minOf(w, h) * CIRCLE_SCALE
            val r = d / 2f
            ComposeLiquidGlass.drawSegment(
                drawScope, 0, (w - d) / 2f, (h - d) / 2f, d, d, FloatArray(8) { r },
                surface.blurRadiusPx, android.graphics.Color.TRANSPARENT, surface.style
            )
        }
    }

    private fun installViews(): Int = CLASSES.sumOf { name ->
        HookEnv.findClass("$BUTTONS.$name").hookAllAfter("onFinishInflate") { chain, _ ->
            val view = chain.thisObject as? View ?: return@hookAllAfter
            OneUiLog.once("qs.header")
            // ViewGroups without a background skip draw(), where the glass is painted.
            view.setWillNotDraw(false)
            ViewGlassUnderlay.attach(view, PrefKeys.FOOTER, { GlassConfig.footerActive }, { GlassConfig.footerTint }, source = ::oval)
            ViewGlassUnderlay.attachPress(view) { GlassConfig.footerActive }
        }
    }

    private fun oval(view: View): Drawable {
        val oval = ovals.getOrPut(view) { GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(FILL) } }
        val size = minOf(view.width, view.height)
        val left = (view.width - size) / 2
        val top = (view.height - size) / 2
        if (oval.bounds.width() != size || oval.bounds.left != left || oval.bounds.top != top) {
            oval.setBounds(left, top, left + size, top + size)
        }
        return oval
    }
}
