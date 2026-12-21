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

    // Resource entry names, cached: scans run on every layout pass. Keyed by the Resources too,
    // since a plugin's ids can collide with SystemUI's.
    private val names = HashMap<Long, String?>()

    fun idName(view: View): String? {
        val id = view.id
        if (id == View.NO_ID) return null
        val key = (System.identityHashCode(view.resources).toLong() shl 32) or (id.toLong() and 0xFFFFFFFFL)
        return names.getOrPut(key) { runCatching { view.resources.getResourceEntryName(id) }.getOrNull() }
    }

    private val ids = HashMap<String, Int>()

    /** [View.findViewById] by entry name in [pkg], with the identifier lookup cached. */
    fun byId(root: View, name: String, pkg: String): View? {
        val id = ids.getOrPut("$pkg:$name") { root.resources.getIdentifier(name, "id", pkg) }
        return if (id == 0) null else root.findViewById(id)
    }
}
