package es.pile.core.ui.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/**
 * Finds and returns the closest Activity in the current Context hierarchy.
 */
fun Context.findActivity(): Activity? {
    var currentContext = this
    while (currentContext is ContextWrapper) {
        if (currentContext is Activity) {
            return currentContext
        }
        currentContext = currentContext.baseContext
    }
    return null
}
