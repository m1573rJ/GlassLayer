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
import com.drdisagree.glasslayer.xposed.hook.hookMatching
import com.drdisagree.glasslayer.xposed.hook.intercept
import com.drdisagree.glasslayer.xposed.systemui.GlassConfig
import com.drdisagree.glasslayer.xposed.systemui.SystemUiModule
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Liquid glass for the One UI 8.5 quick panel.
 *
 * One UI 8.5 draws the panel with Samsung's own Compose tree
 * (com.android.systemui.samsung.quicksetting). Each surface below ends in one
 * `Modifier.background(color, shape)` made directly inside one composable, usually after a
 * `Modifier.clip(roundedShape)`. While that composable runs we remember the last clip shape,
 * then rewrite its first matching background: tinted colour on top, glass drawn behind it.
 */
object OneUiQsGlass {

    private const val UI = "${SystemUiModule.PACKAGE}.samsung.quicksetting.ui"
    private const val BACKGROUND_KT = "androidx.compose.foundation.BackgroundKt"
    private const val CLIP_KT = "androidx.compose.ui.draw.ClipKt"
    private const val RECTANGLE_SHAPE_KT = "androidx.compose.ui.graphics.RectangleShapeKt"

    private const val SATURATED = 0.25f
    private const val TRACK_MAX_ALPHA = 0.5f

    private enum class Scope(val className: String, val method: Regex, val surfaceKey: String) {
        TILE("$UI.tiles.IconTextTileBackgroundKt", Regex("IconTextTileBackground"), PrefKeys.TILES),
        ROUND("$UI.tiles.RoundIconKt", Regex("RoundIcon-.*"), PrefKeys.TILES),
        FOLDER("$UI.folder.QuickTileFolderSceneMainKt", Regex("QuickTileFolderSceneMain"), PrefKeys.TILES),
        DRAWER("$UI.tiles.QuickTileDrawerKt", Regex("QuickTileDrawer"), PrefKeys.TILES),
        BAR("$UI.tiles.BidirectionalBarKt", Regex("BidirectionalBar-.*"), PrefKeys.BRIGHTNESS),
        MEDIA("$UI.media.components.MediaPlayerPageKt", Regex("MediaPlayerPage-.*"), PrefKeys.MEDIA),
        DETAIL("$UI.details.PopupDetailSceneKt", Regex("DetailBG-.*"), PrefKeys.DIALOGS),
        MENU("$UI.panel.ContextMenuKt", Regex("ContextMenu-.*"), PrefKeys.DIALOGS);

        val active: Boolean
            get() = when (this) {
                TILE, ROUND, FOLDER, DRAWER -> GlassConfig.tilesActive
                BAR -> GlassConfig.brightnessActive
                MEDIA -> GlassConfig.mediaActive
                DETAIL, MENU -> GlassConfig.dialogsActive
            }

        fun tint(argb: Int): Float = when (this) {
            TILE, FOLDER, DRAWER -> GlassConfig.tileTint
            ROUND -> if (isSaturated(argb)) GlassConfig.activeTileTint else GlassConfig.tileTint
            BAR -> GlassConfig.brightnessTint
            MEDIA -> GlassConfig.mediaTint
            DETAIL, MENU -> GlassConfig.dialogTint
        }
    }

    private class Frame(val scope: Scope) {
        var clipShape: Any? = null
        var consumed = false
    }

    private val stack = ThreadLocal.withInitial { ArrayDeque<Frame>() }
    private val recomposeScopes = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val rectangleShape: Any? by lazy {
        try {
            HookEnv.findClass(RECTANGLE_SHAPE_KT)?.getDeclaredField("RectangleShape")?.apply { isAccessible = true }?.get(null)
        } catch (_: Throwable) {
            null
        }
    }

    fun install(): Int {
        var hooks = Scope.entries.sumOf { wrap(it) }
        if (hooks == 0) return 0

        HookEnv.findClass(CLIP_KT)?.declaredMethods?.firstOrNull { it.name == "clip" && it.parameterTypes.size == 2 }
            ?.intercept { chain ->
                stack.get().lastOrNull()?.takeIf { !it.consumed }?.clipShape = chain.args[1]
                chain.proceed()
            }?.let { hooks++ }

        HookEnv.findClass(BACKGROUND_KT)?.declaredMethods?.firstOrNull { method ->
            val types = method.parameterTypes
            method.name.startsWith("background-") && types.size == 3 &&
                types[0].name == ComposeToolkit.MODIFIER_CLASS &&
                types[1] == Long::class.javaPrimitiveType &&
                types[2].name == ComposeToolkit.SHAPE_CLASS
        }?.intercept { chain ->
            val frame = stack.get().lastOrNull()
            if (frame == null || frame.consumed || !frame.scope.active) {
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

    private fun wrap(scope: Scope): Int =
        HookEnv.findClass(scope.className).hookMatching(scope.method) { chain ->
            val method = chain.executable as Method
            val index = method.parameterTypes.indexOfFirst { it.name == ComposeToolkit.COMPOSER_CLASS }
            chain.args.getOrNull(index)?.call("getRecomposeScope")?.let { recomposeScopes.add(it) }
            val deque = stack.get()
            deque.addLast(Frame(scope))
            try {
                chain.proceed()
            } finally {
                deque.removeLastOrNull()
            }
        }

    private fun rewrite(frame: Frame, args: Array<Any?>): Boolean {
        val modifier = args[0] ?: return false
        val argb = (args[1] as? Long)?.let(ComposeToolkit::toArgb) ?: return false
        val shape = args[2]

        when (frame.scope) {
            // The bar fill is opaque accent; the track is a faint white layer.
            Scope.BAR -> if (Color.alpha(argb) / 255f > TRACK_MAX_ALPHA) return false
            else -> Unit
        }
        // A rectangle background sits inside a rounded clip: the glass takes the clip's shape.
        val glassShape = (if (shape == null || shape === rectangleShape) frame.clipShape else shape)
            ?: return false.also { OneUiLog.once("qs.${frame.scope}.noshape") }
        // RoundIcon draws a few backgrounds; only the one clipped to a circle is the tile itself.
        if (frame.scope == Scope.ROUND && glassShape !== ComposeToolkit.circleShape) return false
        frame.consumed = true
        OneUiLog.once("qs.${frame.scope}")

        val scope = frame.scope
        val drawer = ComposeModifiers.proxy("OneUiQsGlass.$scope") { drawScope ->
            if (!scope.active) return@proxy
            val surface = GlassConfig.surface(scope.surfaceKey)
            Guard.run("OneUiQsGlass.$scope", Unit) {
                ComposeLiquidGlass.draw(drawScope, glassShape, surface.blurRadiusPx, Color.TRANSPARENT, surface.style)
                Unit
            }
        } ?: return false
        args[0] = ComposeModifiers.drawBehind(modifier, drawer) ?: return false
        val alpha = (Color.alpha(argb) * scope.tint(argb)).roundToInt().coerceIn(0, 255)
        args[1] = ComposeToolkit.colorOf(ColorUtils.setAlphaComponent(argb, alpha))
        return true
    }

    private fun isSaturated(argb: Int): Boolean {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        return hsl[1] > SATURATED && Color.alpha(argb) > 0
    }
}
