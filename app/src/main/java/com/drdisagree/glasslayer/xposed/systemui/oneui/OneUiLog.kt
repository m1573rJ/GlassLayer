package com.drdisagree.glasslayer.xposed.systemui.oneui

import com.drdisagree.glasslayer.xposed.hook.HookEnv
import java.util.concurrent.ConcurrentHashMap

/** One line per surface the first time a One UI hook actually draws, so reports show what ran. */
internal object OneUiLog {
    private val seen = ConcurrentHashMap.newKeySet<String>()

    fun once(key: String, detail: () -> String = { "" }) {
        if (seen.add(key)) HookEnv.log("OneUi $key active ${detail()}".trimEnd())
    }
}
