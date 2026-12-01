package com.salamat.messenger

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.max

/** Keeps screens readable when Android draws edge-to-edge behind the system bars. */
object Insets {

    fun top(view: View) {
        val baseTop = view.paddingTop
        ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            target.setPadding(
                target.paddingLeft,
                baseTop + bars.top,
                target.paddingRight,
                target.paddingBottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    fun bottom(view: View, includeKeyboard: Boolean = false) {
        val baseBottom = view.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val bottom = if (includeKeyboard) {
                val keyboard = insets.getInsets(WindowInsetsCompat.Type.ime())
                max(bars.bottom, keyboard.bottom)
            } else {
                bars.bottom
            }
            target.setPadding(
                target.paddingLeft,
                target.paddingTop,
                target.paddingRight,
                baseBottom + bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }

    fun vertical(view: View) {
        val baseTop = view.paddingTop
        val baseBottom = view.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { target, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            target.setPadding(
                target.paddingLeft,
                baseTop + bars.top,
                target.paddingRight,
                baseBottom + bars.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(view)
    }
}
