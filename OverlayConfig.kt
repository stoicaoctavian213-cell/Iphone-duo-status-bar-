package com.example.ringstatusbar

import android.content.Context

object OverlayConfig {
    private const val PREFS_NAME = "ring_statusbar_prefs"
    private const val KEY_SCALE = "scale_percent"
    private const val KEY_OFFSET_X = "offset_x_dp"
    private const val KEY_OFFSET_Y = "offset_y_dp"

    fun loadScalePercent(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_SCALE, 100)
            .coerceIn(50, 200)

    fun saveScalePercent(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_SCALE, value.coerceIn(50, 200))
            .apply()
    }

    fun loadOffsetXdp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_OFFSET_X, 0)
            .coerceIn(-300, 300)

    fun saveOffsetXdp(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_OFFSET_X, value.coerceIn(-300, 300))
            .apply()
    }

    fun loadOffsetYdp(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_OFFSET_Y, 0)
            .coerceIn(-120, 200)

    fun saveOffsetYdp(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_OFFSET_Y, value.coerceIn(-120, 200))
            .apply()
    }

    private const val KEY_MODE = "display_mode"

    fun loadMode(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_MODE, 0)
            .let { if (it == 1) 1 else 0 }

    fun saveMode(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_MODE, if (value == 1) 1 else 0)
            .apply()
    }
}
