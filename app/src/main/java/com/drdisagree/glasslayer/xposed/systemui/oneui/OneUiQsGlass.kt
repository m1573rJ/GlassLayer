package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.graphics.Color
import android.os.Handler
import android.os.Looper
import androidx.core.graphics.ColorUtils
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.compose.ComposeModifiers
import com.drdisagree.glasslayer.xposed.compose.ComposeToolkit
import com.drdisagree.glasslayer.xposed.glass.ComposeLiquidGlass
import com.drdisagree.glasslayer.xposed.hook.Guard
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.call
import com.drdisagree.glasslayer.xposed.hook.field
import com.drdisagree.glasslayer.xposed.hook.hookMatching
import com.drdisagree.glasslayer.xposed.hook.intercept
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Liquid glass for the One UI 8.5 quick panel.
 *
 * One UI 8.5 does not use the AOSP Compose tiles (qs.panels.ui.compose) nor the old
 * SecQSTileView views. The panel is Samsung's own Compose tree under
 * com.android.systemui.samsung.quicksetting. Every surface we care about ends in a
 * single `Modifier.background(color, shape)` call made directly inside one composable:
 *
 *  - IconTextTileBackground: big tiles (Wi-Fi, Bluetooth...) -> tile body
 *  - RoundIcon-*: round toggle tiles -> circle, CircleShape
 *  - BidirectionalBar-*: brightness and volume bars -> track, white at 15% alpha
 *
 * We mark which composable is running, then rewrite that background call: the colour gets
 * the user's tint and a drawBehind with the glass renderer goes underneath it.
 */
object OneUiQsGlass {

    private const val TILES_UI = "${SystemUiModule.PACKAGE}.samsung.quicksetting.ui.tiles"
    private const val TILE_BACKGROUND_KT = "$TILES_UI.IconTextTileBackgroundKt"
    private const val ROUND_ICON_KT = "$TILES_UI.RoundIconKt"
    private const val BIDIRECTIONAL_BAR_KT = "$TILES_UI.BidirectionalBarKt"
    private const val BACKGROUND_KT = "androidx.compose.foundation.BackgroundKt"

    private const val SATURATED = 0.25f
    private const val TRACK_MAX_ALPHA = 0.5f

    private enum class Scope { TILE, ROUND, BAR }

    private class Frame(val scope: Scope, val cellRadius: Float?) {
        var consumed = false
    }

    private val stack = ThreadLocal.withInitial { ArrayDeque<Frame>() }
    private val recomposeScopes = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val mainHandler = Handler(Looper.getMainLooper())

    fun install(): Int {
        var hooks = 0
        hooks += wrap(HookEnv.findClass(TILE_BACKGROUND_KT), Regex("IconTextTileBackground")) { args ->
            Frame(Scope.TILE, cellRadius(args.firstOrNull()))
        }
        hooks += wrap(HookEnv.findClass(ROUND_ICON_KT), Regex("RoundIcon-.*")) { Frame(Scope.ROUND, null) }
        hooks += wrap(HookEnv.findClass(BIDIRECTIONAL_BAR_KT), Regex("BidirectionalBar-.*")) { Frame(Scope.BAR, null) }
        if (hooks == 0) return 0

        val background = HookEnv.findClass(BACKGROUND_KT)?.declaredMethods?.firstOrNull { method ->
            val types = method.parameterTypes
            method.name.startsWith("background-") && types.size == 3 &&
                types[0].name == ComposeToolkit.MODIFIER_CLASS &&
                types[1] == Long::class.javaPrimitiveType &&
                types[2].name == ComposeToolkit.SHAPE_CLASS
        } ?: return 0
        background.intercept { chain ->
            val frame = stack.get().lastOrNull()
            if (frame == null || frame.consumed || !enabled(frame.scope)) {
                chain.proceed()
            } else {
                val values = chain.args.toTypedArray<Any?>()
                if (rewrite(frame, values)) chain.proceed(values) else chain.proceed()
            }
        }?.let { hooks++ }
        return hooks
    }

    fun refresh() {
        mainHandler.post {
            recomposeScopes.toList().forEach { it.call("invalidateForResult", null) }
        }
    }

    private fun enabled(scope: Scope): Boolean = when (scope) {
        Scope.TILE, Scope.ROUND -> GlassConfig.tilesActive
        Scope.BAR -> GlassConfig.brightnessActive
    }

    private fun wrap(type: Class<*>?, name: Regex, frame: (List<Any?>) -> Frame): Int =
        type.hookMatching(name) { chain ->
            val method = chain.executable as Method
            val args = chain.args
            captureRecomposeScope(method, args)
            val deque = stack.get()
            deque.addLast(frame(args))
            try {
                chain.proceed()
            } finally {
                deque.removeLastOrNull()
            }
        }

    private fun captureRecomposeScope(method: Method, args: List<Any?>) {
        val index = method.parameterTypes.indexOfFirst { it.name == ComposeToolkit.COMPOSER_CLASS }
        args.getOrNull(index)?.call("getRecomposeScope")?.let { recomposeScopes.add(it) }
    }

    /** IconTextTileBackground rounds with min(cell width, cell height) / 2 in px. */
    private fun cellRadius(scope: Any?): Float? {
        val packed = scope.field("cellSize") as? Long ?: return null
        val width = Float.fromBits((packed ushr 32).toInt())
        val height = Float.fromBits((packed and 0xFFFFFFFFL).toInt())
        return if (width > 0f && height > 0f) min(width, height) / 2f else null
    }

    private fun rewrite(frame: Frame, args: Array<Any?>): Boolean {
        val modifier = args[0] ?: return false
        val color = args[1] as? Long ?: return false
        val shape = args[2]
        val argb = ComposeToolkit.toArgb(color) ?: return false

        when (frame.scope) {
            // RoundIcon draws a few backgrounds; only the circle is the tile itself.
            Scope.ROUND -> if (shape == null || shape !== ComposeToolkit.circleShape) return false
            // The fill of the bar is opaque accent; the track is a faint white layer.
            Scope.BAR -> if (Color.alpha(argb) / 255f > TRACK_MAX_ALPHA) return false
            Scope.TILE -> Unit
        }
        frame.consumed = true

        val surfaceKey = if (frame.scope == Scope.BAR) PrefKeys.BRIGHTNESS else PrefKeys.TILES
        val drawer = ComposeModifiers.proxy("OneUiQsGlass.${frame.scope}") { drawScope ->
            drawGlass(drawScope, frame, shape, surfaceKey)
        } ?: return false
        val glassModifier = ComposeModifiers.drawBehind(modifier, drawer) ?: return false

        args[0] = glassModifier
        args[1] = ComposeToolkit.colorOf(tinted(frame.scope, argb))
        return true
    }

    private fun tinted(scope: Scope, argb: Int): Int {
        val factor = when (scope) {
            Scope.TILE -> GlassConfig.tileTint
            Scope.ROUND -> if (isSaturated(argb)) GlassConfig.activeTileTint else GlassConfig.tileTint
            Scope.BAR -> GlassConfig.brightnessTint
        }
        val alpha = (Color.alpha(argb) * factor).roundToInt().coerceIn(0, 255)
        return ColorUtils.setAlphaComponent(argb, alpha)
    }

    private fun isSaturated(argb: Int): Boolean {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        return hsl[1] > SATURATED && Color.alpha(argb) > 0
    }

    private fun drawGlass(drawScope: Any, frame: Frame, shape: Any?, surfaceKey: String) {
        if (!enabled(frame.scope)) return
        val surface = GlassConfig.surface(surfaceKey)
        Guard.run("OneUiQsGlass.${frame.scope}", Unit) {
            when (frame.scope) {
                Scope.ROUND -> if (shape != null) {
                    ComposeLiquidGlass.draw(drawScope, shape, surface.blurRadiusPx, Color.TRANSPARENT, surface.style)
                }
                Scope.TILE -> ComposeLiquidGlass.drawRounded(
                    drawScope, frame.cellRadius, surface.blurRadiusPx, Color.TRANSPARENT, surface.style
                )
                Scope.BAR -> ComposeLiquidGlass.drawRounded(
                    drawScope, null, surface.blurRadiusPx, Color.TRANSPARENT, surface.style
                )
            }
            Unit
        }
    }
}
