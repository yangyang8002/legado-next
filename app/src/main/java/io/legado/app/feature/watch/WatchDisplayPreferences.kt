package io.legado.app.feature.watch

import android.content.Context

/**
 * 手表显示形态的本地偏好。
 *
 * Wear OS 通常能通过 `Configuration.isScreenRound` 正确识别圆屏，但部分手表/模拟器会误报，
 * 而自动猜测错误的布局策略会导致按钮落到圆弧外无法点击。因此首次进入时让用户明确选择
 * 圆屏 / 方屏，并在此后记住选择；配置页也保留修改入口。
 *
 * 仅保存 UI 形态，不进入业务备份，也不影响手机端。
 */
object WatchDisplayPreferences {
    internal const val PREFS_NAME = "watch_upload_display"
    internal const val KEY_SHAPE = "screen_shape"
    internal const val KEY_SHAPE_SETUP_COMPLETE = "shape_setup_complete"

    fun readShape(context: Context): WatchScreenShape? =
        watchScreenShapeFromStorage(readPreferences(context).getString(KEY_SHAPE, null))

    fun isShapeSetupComplete(context: Context): Boolean =
        readPreferences(context).getBoolean(KEY_SHAPE_SETUP_COMPLETE, false)

    fun saveShape(context: Context, shape: WatchScreenShape) {
        readPreferences(context).edit()
            .putString(KEY_SHAPE, shape.toStorageValue())
            .apply()
    }

    fun markShapeSetupComplete(context: Context) {
        readPreferences(context).edit()
            .putBoolean(KEY_SHAPE_SETUP_COMPLETE, true)
            .apply()
    }

    private fun readPreferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}

/** 纯函数，便于 JVM 单测；未知/损坏值返回 null。 */
fun watchScreenShapeFromStorage(value: String?): WatchScreenShape? = when (value?.trim()?.lowercase()) {
    "round" -> WatchScreenShape.Round
    "square" -> WatchScreenShape.Square
    else -> null
}

fun WatchScreenShape.toStorageValue(): String = when (this) {
    WatchScreenShape.Round -> "round"
    WatchScreenShape.Square -> "square"
}
