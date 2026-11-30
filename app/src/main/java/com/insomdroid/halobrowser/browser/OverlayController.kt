package com.insomdroid.halobrowser.browser

import android.view.View
import android.view.WindowManager

/**
 * Owns overlay window attachment and teardown. Callers retain ownership of the
 * views and their layout parameters; this class only manages WindowManager.
 */
internal class OverlayController(
    private val windowManager: WindowManager
) {
    private val attachedViews = LinkedHashSet<View>()

    fun add(view: View, params: WindowManager.LayoutParams) {
        if (view in attachedViews) return
        windowManager.addView(view, params)
        attachedViews.add(view)
    }

    fun update(view: View, params: WindowManager.LayoutParams) {
        if (view !in attachedViews) return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: IllegalArgumentException) {
            attachedViews.remove(view)
        }
    }

    fun remove(view: View) {
        if (!attachedViews.remove(view)) return
        try {
            windowManager.removeView(view)
        } catch (_: IllegalArgumentException) {
            // The system may already have detached the overlay during teardown.
        }
    }

    fun removeAll() {
        attachedViews.toList().forEach(::remove)
    }

    fun isAttached(view: View): Boolean = view in attachedViews
}
