package com.drdisagree.glasslayer.xposed.systemui

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import com.drdisagree.glasslayer.data.source.PrefKeys
import com.drdisagree.glasslayer.xposed.hook.Guard
import com.drdisagree.glasslayer.xposed.hook.HookEnv
import com.drdisagree.glasslayer.xposed.hook.field
import com.drdisagree.glasslayer.xposed.hook.intercept

object ToastGlass {

    private const val SYSTEM_UI_TOAST = "${SystemUiModule.PACKAGE}.toast.SystemUIToast"
    private const val TOAST_VIEW = "mToastView"

    fun install(): Int = HookEnv.findClass(SYSTEM_UI_TOAST)
        ?.declaredConstructors
        ?.count { constructor ->
            constructor.intercept { chain ->
                val result = chain.proceed()
                val view = chain.thisObject.field(TOAST_VIEW) as? View
                if (view != null) Guard.run("ToastGlass.view", Unit) {
                    oneUiFrame(view)
                    wrapTree(view)
                }
                result
            } != null
        }
        ?: 0

    // One UI's toast frame is a nine-patch with Samsung's own view blur, so there is no shape to
    // glass. Swap in a light rounded fill and drop the blur; the glass draws the rest.
    private fun oneUiFrame(view: View) {
        if (!GlassConfig.toastsActive || view.background == null || SolidShapes.of(view.background) != null) return
        val id = view.resources.getIdentifier("sem_toast_corner_radius", "dimen", SystemUiModule.PACKAGE)
        val radius = if (id != 0) view.resources.getDimension(id) else 999f
        view.background = GradientDrawable().apply {
            cornerRadius = radius
            setColor(ONE_UI_FILL)
        }
        runCatching { view.javaClass.getMethod("semSetBlurInfo", SEM_BLUR_INFO).invoke(view, null) }
    }

    private const val ONE_UI_FILL = 0x40000000
    private val SEM_BLUR_INFO by lazy { Class.forName("android.view.SemBlurInfo") }

    private fun wrapTree(view: View) {
        if (!ViewGlassUnderlay.isAttached(view) && SolidShapes.of(view.background) != null) {
            ViewGlassUnderlay.attach(view, PrefKeys.TOASTS, { GlassConfig.toastsActive }, { GlassConfig.toastTint })
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) wrapTree(view.getChildAt(index))
        }
    }
}
