package com.obpartner.app.widget.core

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceModifier
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import com.obpartner.app.calendar.WidgetThemeConfig
import com.obpartner.app.widget.calendar.CalendarWidget
import com.obpartner.app.widget.tasks.TasksWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 桌面微件响应式尺寸档位
 * 基于 Glance SizeMode.Responsive，按桌面实际拉伸尺寸自动选择最佳布局
 */
enum class WidgetSizeTier {
    COMPACT, // 2×2 方形紧凑
    WIDE,    // 3×2 / 4×2 横版宽屏
    TALL,    // 2×3 / 3×3 竖版长屏
    LARGE;   // 4×3 / 4×4 大屏完整

    val isNarrow: Boolean get() = this == COMPACT || this == TALL
    val isShort: Boolean get() = this == COMPACT || this == WIDE

    companion object {
        val COMPACT_SIZE = DpSize(110.dp, 110.dp)
        val WIDE_SIZE = DpSize(185.dp, 110.dp)
        val TALL_SIZE = DpSize(110.dp, 185.dp)
        val LARGE_SIZE = DpSize(185.dp, 185.dp)

        val RESPONSIVE_MODE: SizeMode = SizeMode.Responsive(
            setOf(COMPACT_SIZE, WIDE_SIZE, TALL_SIZE, LARGE_SIZE)
        )

        fun from(size: DpSize): WidgetSizeTier {
            val isWide = size.width >= 180.dp
            val isTall = size.height >= 180.dp
            return when {
                isWide && isTall -> LARGE
                isWide && !isTall -> WIDE
                !isWide && isTall -> TALL
                else -> COMPACT
            }
        }
    }
}

/**
 * 统一的毛玻璃/多主题微件外层容器
 */
@Composable
fun WidgetGlassShell(
    theme: WidgetThemeConfig,
    compact: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(theme.glassBorder)
            .cornerRadius(if (compact) 14.dp else 18.dp)
            .padding(1.dp)
    ) {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(theme.widgetBg)
                .cornerRadius(if (compact) 13.dp else 17.dp)
                .padding(if (compact) 6.dp else 8.dp),
            content = content
        )
    }
}

/**
 * 桌面微件统一刷新管理器（全项目唯一入口）
 */
object WidgetRefreshManager {

    suspend fun refreshCalendar(context: Context) {
        try {
            CalendarWidget().updateAll(context)
        } catch (_: Exception) {}
    }

    suspend fun refreshTasks(context: Context) {
        try {
            TasksWidget().updateAll(context)
        } catch (_: Exception) {}
    }

    suspend fun refreshAll(context: Context) {
        refreshCalendar(context)
        refreshTasks(context)
    }

    fun refreshAllAsync(context: Context) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            refreshAll(appContext)
        }
    }

    fun refreshTasksAsync(context: Context) {
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            refreshTasks(appContext)
        }
    }
}
