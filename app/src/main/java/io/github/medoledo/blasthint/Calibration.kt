package io.github.medoledo.blasthint

import android.content.Context
import android.util.Log

data class SlotPoint(val x: Float, val y: Float)

data class Calibration(
    val gridLeft: Float,
    val gridTop: Float,
    val gridRight: Float,
    val gridBottom: Float,
    val slots: List<SlotPoint>,
    val miniCell: Float
) {
    val cell: Float get() = (gridRight - gridLeft) / 8f
    val cellH: Float get() = (gridBottom - gridTop) / 8f
}

object CalibrationStore {

    private const val TAG = "BlastHint"
    private const val PREFS = "blasthint_prefs"

    private const val KEY_CALIBRATED = "calibrated"
    private const val KEY_GRID_LEFT = "grid_left"
    private const val KEY_GRID_TOP = "grid_top"
    private const val KEY_GRID_RIGHT = "grid_right"
    private const val KEY_GRID_BOTTOM = "grid_bottom"
    private const val KEY_SLOT_1_X = "slot_1_x"
    private const val KEY_SLOT_1_Y = "slot_1_y"
    private const val KEY_SLOT_2_X = "slot_2_x"
    private const val KEY_SLOT_2_Y = "slot_2_y"
    private const val KEY_SLOT_3_X = "slot_3_x"
    private const val KEY_SLOT_3_Y = "slot_3_y"
    private const val KEY_MINI_CELL = "mini_cell"

    fun save(context: Context, calibration: Calibration) {
        val slots = calibration.slots
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_CALIBRATED, true)
            .putFloat(KEY_GRID_LEFT, calibration.gridLeft)
            .putFloat(KEY_GRID_TOP, calibration.gridTop)
            .putFloat(KEY_GRID_RIGHT, calibration.gridRight)
            .putFloat(KEY_GRID_BOTTOM, calibration.gridBottom)
            .putFloat(KEY_SLOT_1_X, slots[0].x)
            .putFloat(KEY_SLOT_1_Y, slots[0].y)
            .putFloat(KEY_SLOT_2_X, slots[1].x)
            .putFloat(KEY_SLOT_2_Y, slots[1].y)
            .putFloat(KEY_SLOT_3_X, slots[2].x)
            .putFloat(KEY_SLOT_3_Y, slots[2].y)
            .putFloat(KEY_MINI_CELL, calibration.miniCell)
            .apply()
        Log.d(TAG, "Calibration saved: $calibration")
    }

    fun load(context: Context): Calibration? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_CALIBRATED, false)) return null
        val calibration = Calibration(
            gridLeft = prefs.getFloat(KEY_GRID_LEFT, 0f),
            gridTop = prefs.getFloat(KEY_GRID_TOP, 0f),
            gridRight = prefs.getFloat(KEY_GRID_RIGHT, 0f),
            gridBottom = prefs.getFloat(KEY_GRID_BOTTOM, 0f),
            slots = listOf(
                SlotPoint(
                    prefs.getFloat(KEY_SLOT_1_X, 0f),
                    prefs.getFloat(KEY_SLOT_1_Y, 0f)
                ),
                SlotPoint(
                    prefs.getFloat(KEY_SLOT_2_X, 0f),
                    prefs.getFloat(KEY_SLOT_2_Y, 0f)
                ),
                SlotPoint(
                    prefs.getFloat(KEY_SLOT_3_X, 0f),
                    prefs.getFloat(KEY_SLOT_3_Y, 0f)
                )
            ),
            miniCell = prefs.getFloat(KEY_MINI_CELL, 0f)
        )
        Log.d(TAG, "Calibration loaded: $calibration")
        return calibration
    }
}
