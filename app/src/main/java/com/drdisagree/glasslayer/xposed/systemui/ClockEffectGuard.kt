package com.drdisagree.glasslayer.xposed.systemui

/**
 * Marks render effects set by the clock glass, so a host that resets effects on its own views
 * (One UI Home on its icons) can be told apart from us. Main thread only.
 */
internal object ClockEffectGuard {
    @JvmField
    var applying = false

    inline fun ours(block: () -> Unit) {
        applying = true
        try {
            block()
        } finally {
            applying = false
        }
    }
}
