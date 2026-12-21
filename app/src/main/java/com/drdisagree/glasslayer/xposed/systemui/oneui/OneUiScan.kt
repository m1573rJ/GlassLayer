package com.drdisagree.glasslayer.xposed.systemui.oneui

import android.view.View
import java.util.Collections
import java.util.WeakHashMap

/**
 * Coalesces tree scans: a layout pass can fire many global-layout callbacks in one frame (and one
 * per frame while scrolling or animating), but one walk per [MIN_GAP_MS] is enough to catch new
 * views. Main thread only.
 */
internal object OneUiScan {

    private const val MIN_GAP_MS = 120L

    private val pending = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val last = WeakHashMap<View, Long>()

    fun later(root: View, block: () -> Unit) {
        if (!pending.add(root)) return
        val wait = ((last[root] ?: 0L) + MIN_GAP_MS - android.os.SystemClock.uptimeMillis()).coerceAtLeast(0L)
        root.postDelayed({
            pending.remove(root)
            last[root] = android.os.SystemClock.uptimeMillis()
            block()
        }, wait)
    }
}
