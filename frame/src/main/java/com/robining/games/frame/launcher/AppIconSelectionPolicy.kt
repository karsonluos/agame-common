package com.robining.games.frame.launcher


/** Persist a selection only after the launcher confirms that its alias is enabled. */
object AppIconSelectionPolicy {
    /** Never retire the old launcher until the selected launcher is confirmed enabled. */
    fun retireOthers(index: Int, total: Int, ensureSelected: () -> Boolean, disable: (Int) -> Boolean): Boolean {
        if (index !in 0 until total) return false
        return try {
            if (!ensureSelected()) return false
            var complete = true
            for (other in 0 until total) {
                if (other != index && !disable(other)) complete = false
            }
            complete
        } catch (_: Exception) {
            false
        }
    }

    fun apply(index: Int, total: Int, enableAndVerify: () -> Boolean, save: () -> Unit): Boolean {
        if (index !in 0 until total) return false
        return try {
            if (!enableAndVerify()) false else {
                save()
                true
            }
        } catch (_: Exception) {
            false
        }
    }
}
